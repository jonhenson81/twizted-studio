cmake_minimum_required(VERSION 3.22.1)
project("twizted_llama" LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=armv8.2-a+dotprod+fp16 -O3 -ffast-math")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=armv8.2-a+dotprod+fp16 -O3 -ffast-math")
endif()
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
# Keep the first Android NDK build CPU-only. Enabling GGML_VULKAN here
# requires SPIRV-Headers and a complete Android Vulkan toolchain in CI.
# Vulkan can be reintroduced as an optional, separately validated backend.
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP ON CACHE BOOL "" FORCE)
# Resolve the root-level llama.cpp submodule directly; the old android/ symlink is invalid in CI.
set(LLAMA_SOURCE_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../../core-cpp/llama.cpp")
add_subdirectory("${LLAMA_SOURCE_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/llama")
add_library(twizted_llama SHARED twizted_llama_bridge.cpp twizted_jni.cpp)
target_include_directories(twizted_llama PRIVATE
    "${LLAMA_SOURCE_DIR}/include"
    "${LLAMA_SOURCE_DIR}/ggml/include"
)
find_library(log-lib log)
find_library(android-lib android)
target_link_libraries(twizted_llama PRIVATE llama ggml ${log-lib} ${android-lib})
