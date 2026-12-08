# Stand-in for the config file SPIRV-Headers installs. ggml-vulkan only asks
# find_package() for it; the headers come from the third_party submodule.
if(NOT TARGET SPIRV-Headers::SPIRV-Headers)
    add_library(SPIRV-Headers::SPIRV-Headers INTERFACE IMPORTED)
    set_target_properties(SPIRV-Headers::SPIRV-Headers PROPERTIES
        INTERFACE_INCLUDE_DIRECTORIES "${CMAKE_CURRENT_LIST_DIR}/../../../third_party/SPIRV-Headers/include")
endif()
set(SPIRV-Headers_FOUND TRUE)
