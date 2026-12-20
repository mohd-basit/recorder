cmake_minimum_required(VERSION 3.22)
project(recorder_whisper C CXX)
set(CMAKE_CXX_STANDARD 17)

# whisper.cpp (MIT licence). In the repository it is the git submodule third_party/whisper.cpp;
# on the owner's Mac it sits in tools/whisper.cpp next to the repos folder.
set(REPO ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../../..)
if(EXISTS ${REPO}/third_party/whisper.cpp/CMakeLists.txt)
    set(WHISPER_DIR ${REPO}/third_party/whisper.cpp)
else()
    set(WHISPER_DIR ${REPO}/../../tools/whisper.cpp)
endif()

# Plain ARMv8.0 so it runs on every 64-bit Android phone: no fp16 or dot-product instructions.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH "armv8-a" CACHE STRING "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
add_subdirectory(${WHISPER_DIR} whisper)

add_library(transcribe SHARED transcribe.c)
target_link_libraries(transcribe whisper log)
target_compile_options(transcribe PRIVATE -O3)
