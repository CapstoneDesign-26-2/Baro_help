cmake_minimum_required(VERSION 3.22.1)
project(baro_whisper LANGUAGES C CXX)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# 실기기 디버그 검증에도 CPU 추론 최적화를 적용한다.
add_compile_options($<$<CONFIG:Debug>:-O2>)
add_subdirectory("${WHISPER_CPP_DIR}" whisper-build EXCLUDE_FROM_ALL)

add_library(baro_whisper SHARED whisper_jni.cpp)
target_sources(baro_whisper PRIVATE $<$<CONFIG:Debug>:${CMAKE_CURRENT_SOURCE_DIR}/../../debug/cpp/whisper_content_probe.cpp>)
target_link_libraries(baro_whisper PRIVATE whisper)
target_link_libraries(baro_whisper PRIVATE $<$<CONFIG:Debug>:log>)
target_compile_features(baro_whisper PRIVATE cxx_std_17)
