/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Minimal JNI bridge between the app and llama.cpp. Owns one llama_model +
 * llama_context + sampler chain per nativeInit() call and exposes a single
 * blocking greedy generate — enough for the deep character scan and the on-device
 * QA feature. Built by scripts/build-llama.sh into app/src/main/jniLibs.
 */

#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <string>
#include <vector>
#include <llama.h>
#include <ggml-backend.h>

#define LOG_TAG "llama_jni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

// llama_backend_init() must be called exactly once per process.
void ensure_backend() {
    static const bool initialized = [] {
        llama_log_set([](ggml_log_level /*level*/, const char * text, void * /*user_data*/) {
            __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, "%s", text ? text : "");
        }, nullptr);
        // ggml_abort() writes the assert text to stderr, which Android drops.
        // Route it to logcat so a failed GGML_ASSERT is actually diagnosable.
        ggml_set_abort_callback([](const char * msg) {
            __android_log_print(ANDROID_LOG_FATAL, LOG_TAG, "ggml abort: %s", msg ? msg : "");
        });
        llama_backend_init();
        const size_t n_devs = ggml_backend_dev_count();
        LOGI("backend has %zu registered device(s)", n_devs);
        for (size_t i = 0; i < n_devs; ++i) {
            ggml_backend_dev_t dev = ggml_backend_dev_get(i);
            LOGI("  device %zu: %s (%s)",
                 i, ggml_backend_dev_name(dev), ggml_backend_dev_description(dev));
        }
        return true;
    }();
    (void) initialized;
}

struct LlamaHandle {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    llama_sampler * sampler = nullptr;
    const llama_vocab * vocab = nullptr;
};

LlamaHandle * handle(jlong ptr) {
    return reinterpret_cast<LlamaHandle *>(ptr);
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_skald_data_llm_LlamaJni_nativeInit(
    JNIEnv * env, jobject /*thiz*/,
    jstring modelPath, jint nCtx, jint nGpuLayers, jint nThreads, jlong seed) {

    ensure_backend();

    const char * path = env->GetStringUTFChars(modelPath, nullptr);
    if (!path) return 0;
    std::string path_str(path);
    env->ReleaseStringUTFChars(modelPath, path);

    auto * h = new (std::nothrow) LlamaHandle();
    if (!h) return 0;

    // Try with the requested GPU offload, then fall back to CPU. A device whose
    // Vulkan driver cannot run the model should degrade, not crash.
    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = nGpuLayers;
    LOGI("loading model with %d gpu layers: %s", nGpuLayers, path_str.c_str());
    h->model = llama_model_load_from_file(path_str.c_str(), mparams);
    if (!h->model) {
        LOGE("gpu load failed, retrying on cpu");
        llama_model_params fallback = llama_model_default_params();
        fallback.n_gpu_layers = 0;
        h->model = llama_model_load_from_file(path_str.c_str(), fallback);
    }
    if (!h->model) {
        LOGE("cpu load failed too");
        delete h;
        return 0;
    }
    LOGI("model loaded ok");

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(nCtx > 0 ? nCtx : 512);
    cparams.n_batch = 512;
    cparams.n_ubatch = 256;
    cparams.n_threads = nThreads;
    cparams.n_threads_batch = nThreads;

    h->ctx = llama_init_from_model(h->model, cparams);
    if (!h->ctx) {
        llama_model_free(h->model);
        delete h;
        return 0;
    }

    h->vocab = llama_model_get_vocab(h->model);

    // Greedy decoding: extraction and QA want the same answer every run.
    h->sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(h->sampler, llama_sampler_init_greedy());

    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_skald_data_llm_LlamaJni_nativeGenerate(
    JNIEnv * env, jobject /*thiz*/, jlong ptr, jstring prompt, jint nPredict) {

    auto * h = handle(ptr);
    if (!h || !h->ctx) return nullptr;

    // Each generate is self-contained: a fresh prompt must start at position 0.
    // Without this, positions accumulate across calls and eventually overflow
    // the context, which makes decode() abort (see report).
    llama_memory_clear(llama_get_memory(h->ctx), true);

    const char * prompt_utf = env->GetStringUTFChars(prompt, nullptr);
    if (!prompt_utf) return nullptr;
    std::string prompt_str(prompt_utf);
    env->ReleaseStringUTFChars(prompt, prompt_utf);

    // Tokenize with special tokens so <|im_start|>/<|im_end|> stay single ids.
    // With a null buffer the first call returns the negative required size.
    const bool add_special = llama_vocab_get_add_bos(h->vocab);
    int n_prompt = llama_tokenize(
        h->vocab, prompt_str.c_str(), static_cast<int32_t>(prompt_str.size()),
        nullptr, 0, add_special, /*parse_special=*/true);
    if (n_prompt <= 0) n_prompt = -n_prompt;
    if (n_prompt <= 0) return nullptr;

    std::vector<llama_token> tokens(static_cast<size_t>(n_prompt));
    const int n_actual = llama_tokenize(
        h->vocab, prompt_str.c_str(), static_cast<int32_t>(prompt_str.size()),
        tokens.data(), n_prompt, add_special, /*parse_special=*/true);
    if (n_actual < 0 || n_actual > n_prompt) return nullptr;
    n_prompt = n_actual;

    // A prompt that does not fit the context must fail gracefully with an empty
    // result, never abort the process.
    const int n_ctx = static_cast<int>(llama_n_ctx(h->ctx));
    if (n_prompt > n_ctx) {
        LOGE("prompt too long: %d tokens > n_ctx %d", n_prompt, n_ctx);
        return nullptr;
    }

    // Decode the prompt in n_batch-sized chunks. llama_decode() asserts when a
    // single batch exceeds n_batch, and the whole prompt may be longer than it.
    // Null batch positions auto-continue from the previous decode, so chunking
    // preserves prompt order.
    const int n_batch = static_cast<int>(llama_n_batch(h->ctx));
    for (int off = 0; off < n_prompt; off += n_batch) {
        const int n_chunk = std::min(n_prompt - off, n_batch);
        llama_batch chunk = llama_batch_get_one(tokens.data() + off, n_chunk);
        const int rc = llama_decode(h->ctx, chunk);
        if (rc != 0) {
            LOGE("prompt decode rc=%d at token %d", rc, off);
            return nullptr;
        }
    }
    LOGI("prompt chars=%zu tokens=%d decode ok", prompt_str.size(), n_prompt);

    std::string output;
    const int max_tokens = nPredict > 0 ? static_cast<int>(nPredict) : 64;
    char piece[128];

    for (int i = 0; i < max_tokens; ++i) {
        const llama_token token = llama_sampler_sample(h->sampler, h->ctx, -1);
        if (llama_vocab_is_eog(h->vocab, token)) {
            LOGI("generation stopped at EOG after %d tokens", i);
            break;
        }

        const int n = llama_token_to_piece(
            h->vocab, token, piece, sizeof(piece), /*lstrip=*/0, /*special=*/false);
        if (n > 0) output.append(piece, static_cast<size_t>(n));

        llama_sampler_accept(h->sampler, token);

        llama_token single = token;
        llama_batch one = llama_batch_get_one(&single, 1);
        const int rc = llama_decode(h->ctx, one);
        if (rc != 0) { // full context or a fatal error; keep what we have
            LOGI("decode rc=%d at token %d", rc, i);
            break;
        }
    }
    LOGI("generated %zu bytes", output.size());

    const jsize len = static_cast<jsize>(output.size());
    jbyteArray result = env->NewByteArray(len);
    if (result) {
        env->SetByteArrayRegion(result, 0, len,
            reinterpret_cast<const jbyte *>(output.data()));
    }
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_skald_data_llm_LlamaJni_nativeSystemInfo(JNIEnv * env, jobject /*thiz*/) {
    const char * info = llama_print_system_info();
    return env->NewStringUTF(info ? info : "unknown");
}

/**
 * The compute devices ggml actually registered, one per line as "name\tdescription".
 *
 * Registration is what decides whether anything can run on the GPU: a backend
 * whose device list is empty was rejected at init (ggml-vulkan requires Vulkan
 * 1.2, and plenty of shipping Android GPUs only expose 1.1), and the runtime
 * falls back to CPU with nothing in logcat to say so. Surfacing the list lets
 * settings tell the user the truth instead of implying a GPU that never engaged.
 *
 * Calls ensure_backend() itself so it works before any model is loaded.
 */
extern "C" JNIEXPORT jstring JNICALL
Java_com_skald_data_llm_LlamaJni_nativeBackendInfo(JNIEnv * env, jobject /*thiz*/) {
    ensure_backend();

    std::string out;
    const size_t n_devs = ggml_backend_dev_count();
    for (size_t i = 0; i < n_devs; ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (dev == nullptr) continue;
        const char * name = ggml_backend_dev_name(dev);
        const char * desc = ggml_backend_dev_description(dev);
        out += name ? name : "unknown";
        out += '\t';
        out += desc ? desc : "";
        out += '\n';
    }
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_skald_data_llm_LlamaJni_nativeFree(JNIEnv * /*env*/, jobject /*thiz*/, jlong ptr) {
    auto * h = handle(ptr);
    if (!h) return;
    if (h->sampler) llama_sampler_free(h->sampler);
    if (h->ctx) llama_free(h->ctx);
    if (h->model) llama_model_free(h->model);
    delete h;
}