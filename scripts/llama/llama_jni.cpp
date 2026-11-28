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
#include <cmath>
#include <thread>
#include <unistd.h>
#include <string>
#include <vector>
#include <llama.h>
#include <ggml.h>
#include <ggml-backend.h>

#define LOG_TAG "llama_jni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

/**
 * Pump stderr into logcat, installed before anything else in this library runs.
 *
 * ggml backends explain themselves with GGML_LOG_*, which defaults to stderr —
 * and Android discards stderr entirely. Worse, the backend registry probes every
 * compiled-in backend while the library is still loading, long before any
 * ggml_log_set() call can take effect, so the one message that says *why* a GPU
 * was rejected is emitted into a void.
 *
 * Every acceleration dead end in this project was diagnosed by guesswork for
 * exactly this reason. A constructor-time pipe costs one thread and makes them
 * say it out loud instead.
 */
__attribute__((constructor(101)))
static void skald_capture_stderr() {
    static int fds[2];
    if (pipe(fds) != 0) return;
    dup2(fds[1], STDERR_FILENO);
    close(fds[1]);

    std::thread([] {
        char buffer[512];
        ssize_t n;
        while ((n = read(fds[0], buffer, sizeof(buffer) - 1)) > 0) {
            buffer[n] = '\0';
            __android_log_print(ANDROID_LOG_INFO, "llama_stderr", "%s", buffer);
        }
    }).detach();
}

namespace {

/** Probe allocation size: 64 MB, comparable to a real model's largest tensor. */
constexpr size_t PROBE_BYTES = 64u * 1024u * 1024u;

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
        // llama_log_set only routes *llama's* messages. ggml's own GGML_LOG_*
        // output — which is where every backend explains why it did not
        // initialise — goes to stderr, and Android discards that. Every
        // acceleration failure this project hit was invisible for exactly this
        // reason, so set ggml's callback explicitly too.
        ggml_log_set([](ggml_log_level /*level*/, const char * text, void * /*user_data*/) {
            __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "%s", text ? text : "");
        }, nullptr);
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
    // n_ubatch must hold a whole sequence for encoder models: llama_context::
    // encode() asserts n_ubatch >= n_tokens, and an embedder processes the
    // sequence in one pass rather than streaming it. At 256 every chunk longer
    // than a couple of sentences aborted the process the moment it was embedded.
    cparams.n_batch = 512;
    cparams.n_ubatch = 512;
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

/**
 * System One decision: score every option label in ONE forward pass.
 *
 * The prompt lists the options under short labels ("A", "B", ...) and ends
 * where the answer would begin. Instead of sampling, this reads the logits of
 * the very next token and returns, per label, the log-sum-exp of the logits of
 * that label's first-token spellings ("A" and " A" tokenize differently, and a
 * model may favour either). The caller softmaxes these into probabilities.
 *
 * Nothing is generated, so nothing can fail to parse: the model can only pick
 * among the options it was given. One prompt decode is the whole cost — the
 * same work generate() does before it emits its first token.
 *
 * Returns null on any failure (bad handle, prompt too long, decode error); the
 * caller treats that as "no decision" and falls back. Same threading contract
 * as nativeGenerate: one call at a time per handle.
 */
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_skald_data_llm_LlamaJni_nativeDecide(
    JNIEnv * env, jobject /*thiz*/, jlong ptr, jstring prompt, jobjectArray labels) {

    auto * h = handle(ptr);
    if (!h || !h->ctx || !labels) return nullptr;
    const jsize n_labels = env->GetArrayLength(labels);
    if (n_labels <= 0) return nullptr;

    // Self-contained, exactly like nativeGenerate: start at position 0.
    llama_memory_clear(llama_get_memory(h->ctx), true);

    const char * prompt_utf = env->GetStringUTFChars(prompt, nullptr);
    if (!prompt_utf) return nullptr;
    std::string prompt_str(prompt_utf);
    env->ReleaseStringUTFChars(prompt, prompt_utf);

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
    if (n_actual <= 0 || n_actual > n_prompt) return nullptr;
    n_prompt = n_actual;

    const int n_ctx = static_cast<int>(llama_n_ctx(h->ctx));
    if (n_prompt > n_ctx) {
        LOGE("decide: prompt too long: %d tokens > n_ctx %d", n_prompt, n_ctx);
        return nullptr;
    }

    // Chunked like nativeGenerate. llama_batch_get_one requests output for the
    // last token of each chunk only, so after the loop the logits at -1 are the
    // next-token distribution after the whole prompt.
    const int n_batch = static_cast<int>(llama_n_batch(h->ctx));
    for (int off = 0; off < n_prompt; off += n_batch) {
        const int n_chunk = std::min(n_prompt - off, n_batch);
        llama_batch chunk = llama_batch_get_one(tokens.data() + off, n_chunk);
        const int rc = llama_decode(h->ctx, chunk);
        if (rc != 0) {
            LOGE("decide: prompt decode rc=%d at token %d", rc, off);
            return nullptr;
        }
    }

    const float * logits = llama_get_logits_ith(h->ctx, -1);
    if (!logits) return nullptr;
    const int n_vocab = llama_vocab_n_tokens(h->vocab);

    std::vector<float> scores(static_cast<size_t>(n_labels), -INFINITY);
    for (jsize i = 0; i < n_labels; ++i) {
        auto * jlabel = static_cast<jstring>(env->GetObjectArrayElement(labels, i));
        if (!jlabel) continue;
        const char * label_utf = env->GetStringUTFChars(jlabel, nullptr);
        std::string label = label_utf ? label_utf : "";
        if (label_utf) env->ReleaseStringUTFChars(jlabel, label_utf);
        env->DeleteLocalRef(jlabel);
        if (label.empty()) continue;

        // First token of each spelling; duplicates (where both spellings share
        // a first token) are counted once so they don't inflate the label.
        std::vector<llama_token> firsts;
        for (const std::string & variant : { label, " " + label }) {
            llama_token buf[16];
            const int n = llama_tokenize(
                h->vocab, variant.c_str(), static_cast<int32_t>(variant.size()),
                buf, 16, /*add_special=*/false, /*parse_special=*/false);
            if (n <= 0) continue;
            if (buf[0] < 0 || buf[0] >= n_vocab) continue;
            if (std::find(firsts.begin(), firsts.end(), buf[0]) == firsts.end()) {
                firsts.push_back(buf[0]);
            }
        }
        if (firsts.empty()) continue;

        float max_logit = -INFINITY;
        for (llama_token t : firsts) max_logit = std::max(max_logit, logits[t]);
        double sum = 0.0;
        for (llama_token t : firsts) sum += std::exp(static_cast<double>(logits[t] - max_logit));
        scores[static_cast<size_t>(i)] = max_logit + static_cast<float>(std::log(sum));
    }
    LOGI("decide: prompt tokens=%d labels=%d", n_prompt, static_cast<int>(n_labels));

    jfloatArray result = env->NewFloatArray(n_labels);
    if (result) env->SetFloatArrayRegion(result, 0, n_labels, scores.data());
    return result;
}

/**
 * Pooled embedding for one text, run on a handle created by nativeInit().
 *
 * The handle is expected to hold an embedding model (any GGUF with a pooling
 * type — BERT-style encoders like bge and nomic, or decoder embedders). The
 * caller serialises access, exactly as with nativeGenerate: llama.cpp owns one
 * native context per handle and concurrent calls on it crash.
 *
 * Returns a jfloatArray of [llama_model_n_embd] floats, normalised to unit
 * length so cosine similarity is a plain dot product downstream. A null result
 * means the input failed to encode — never an abort.
 */
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_skald_data_llm_LlamaJni_nativeEmbed(
    JNIEnv * env, jobject /*thiz*/, jlong ptr, jstring text) {

    auto * h = handle(ptr);
    if (!h || !h->ctx) return nullptr;

    const char * text_utf = env->GetStringUTFChars(text, nullptr);
    if (!text_utf) return nullptr;
    std::string text_str(text_utf);
    env->ReleaseStringUTFChars(text, text_utf);

    // Each embed is self-contained: a fresh prompt must start at position 0,
    // exactly as nativeGenerate does before decoding.
    llama_memory_clear(llama_get_memory(h->ctx), true);

    // Encoder models (bge, nomic) need their [CLS]/BOS token; decoder embedders
    // are handled the same way the generation path tokenises.
    const bool add_special = llama_vocab_get_add_bos(h->vocab);
    int n_prompt = llama_tokenize(
        h->vocab, text_str.c_str(), static_cast<int32_t>(text_str.size()),
        nullptr, 0, add_special, /*parse_special=*/true);
    if (n_prompt <= 0) n_prompt = -n_prompt;
    if (n_prompt <= 0) return nullptr;

    std::vector<llama_token> tokens(static_cast<size_t>(n_prompt));
    const int n_actual = llama_tokenize(
        h->vocab, text_str.c_str(), static_cast<int32_t>(text_str.size()),
        tokens.data(), n_prompt, add_special, /*parse_special=*/true);
    if (n_actual < 0 || n_actual > n_prompt) return nullptr;
    n_prompt = n_actual;

    // Truncate rather than refuse.
    //
    // BGE and friends have a hard 512-token window, and a chunk that exceeds it
    // is normal prose, not an error — returning null here left holes in the
    // index for exactly the longest, most content-rich passages. The encoder
    // also cannot split across ubatches, so the ceiling is whichever of the
    // context and the micro-batch is smaller.
    const int n_ctx = static_cast<int>(llama_n_ctx(h->ctx));
    const int n_ubatch = static_cast<int>(llama_n_ubatch(h->ctx));
    const int limit = std::min(n_ctx, n_ubatch);
    if (n_prompt > limit) {
        LOGI("embed truncated: %d tokens -> %d", n_prompt, limit);
        n_prompt = limit;
    }

    // A pooled embedding needs the sequence marked for output, which
    // llama_batch_get_one() (logits = nullptr) does not do. Build the batch by
    // hand with logits set for every token, as the embedding example does.
    llama_batch batch = llama_batch_init(n_prompt, /*embd=*/0, /*n_seq_max=*/1);
    for (int i = 0; i < n_prompt; ++i) {
        batch.token[i] = tokens[i];
        batch.pos[i] = i;
        batch.n_seq_id[i] = 1;
        batch.seq_id[i][0] = 0;
        batch.logits[i] = 1;
    }
    batch.n_tokens = n_prompt;

    const int n_embd = llama_model_n_embd_out(h->model);
    jfloatArray result = nullptr;

    // Pooled embedding models in GGUF carry their pooling type; the context
    // adopts it automatically from the model. Routing by encoder presence so
    // BERT-style encoders take the encode path and decoder embedders decode.
    int rc;
    if (llama_model_has_encoder(h->model)) {
        rc = llama_encode(h->ctx, batch);
    } else {
        llama_set_embeddings(h->ctx, true);
        rc = llama_decode(h->ctx, batch);
    }

    if (rc == 0) {
        const float * embd = llama_get_embeddings_seq(h->ctx, 0);
        if (embd) {
            // Normalise here so the Kotlin side never has to renormalise.
            std::vector<float> norm(embd, embd + n_embd);
            float sum = 0.0f;
            for (float x : norm) sum += x * x;
            const float mag = std::sqrt(sum);
            if (mag > 0.0f) {
                for (float & x : norm) x /= mag;
            }

            result = env->NewFloatArray(n_embd);
            if (result) {
                env->SetFloatArrayRegion(result, 0, n_embd, norm.data());
            }
        } else {
            LOGE("embed: no pooled embedding returned (pooling not set in GGUF?)");
        }
    } else {
        LOGE("embed: encode/decode rc=%d", rc);
    }

    llama_batch_free(batch);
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
/**
 * Ask each non-CPU device to actually allocate memory, and report which manage it.
 *
 * Registration is not function. A Mali-G76 on a Vulkan 1.1 driver enumerates
 * happily, reports itself as a usable GPU, and then returns a null buffer the
 * first time a model is loaded — which ggml dereferences, taking the whole
 * process down with SIGSEGV inside ggml_backend_alloc_ctx_tensors_from_buft.
 * Nothing above the JNI can catch that; by the time Kotlin would hear about it
 * the app is gone.
 *
 * So the same allocation is performed here first, on a buffer big enough to be
 * meaningful, with the null check ggml itself omits. A device that cannot do
 * this is never offered layers, and a broken driver costs a few milliseconds at
 * startup instead of a crash on every model load.
 *
 * Returns one line per device: "name\tdescription\tOK|FAIL|CPU".
 */
extern "C" JNIEXPORT jstring JNICALL
Java_com_skald_data_llm_LlamaJni_nativeProbeBackends(JNIEnv * env, jobject /*thiz*/) {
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
        out += '\t';

        if (ggml_backend_dev_type(dev) == GGML_BACKEND_DEVICE_TYPE_CPU) {
            out += "CPU\n";
            continue;
        }

        bool ok = false;
        ggml_backend_buffer_type_t buft = ggml_backend_dev_buffer_type(dev);
        if (buft != nullptr) {
            // Large enough that a driver which only fakes small allocations is
            // caught, small enough not to matter if it succeeds.
            ggml_backend_buffer_t buffer =
                ggml_backend_buft_alloc_buffer(buft, PROBE_BYTES);
            if (buffer != nullptr) {
                ok = true;
                ggml_backend_buffer_free(buffer);
            }
        }
        LOGI("probe: %s -> %s", name ? name : "?", ok ? "OK" : "FAIL");
        out += ok ? "OK\n" : "FAIL\n";
    }
    return env->NewStringUTF(out.c_str());
}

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