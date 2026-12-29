cmake_minimum_required(VERSION 3.22.1)
project(canis_buddy_runtime LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 11)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

get_filename_component(BUDDY_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../.." ABSOLUTE)

# Apply 16 KB ELF page alignment before creating shared targets. Keep the
# target-level option below as an explicit contract for canis_jni as well.
# This protects every Android shared object produced by this CMake project.
if(ANDROID)
    set(CMAKE_SHARED_LINKER_FLAGS
        "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384")
endif()

add_library(canis_core STATIC
    "${BUDDY_ROOT}/canis/src/buddy_runtime.cpp"
    "${BUDDY_ROOT}/canis/src/durable_memory.cpp"
    "${BUDDY_ROOT}/canis/src/entropy.cpp"
    "${BUDDY_ROOT}/canis/src/auth_transport.cpp"
)
target_include_directories(canis_core PUBLIC "${BUDDY_ROOT}/canis/include")
target_compile_features(canis_core PUBLIC cxx_std_11)

add_library(canis_jni SHARED
    "${BUDDY_ROOT}/canis/src/jni_memory_bridge.cpp"
    "${BUDDY_ROOT}/canis/src/jni_team_bridge.cpp"
)
target_include_directories(canis_jni PRIVATE "${BUDDY_ROOT}/canis/include")
target_compile_features(canis_jni PRIVATE cxx_std_11)

# Android 15+ devices may use 16 KB memory pages. The release guard checks
# every AArch64 LOAD segment in this library, not just the APK packaging mode.
if(ANDROID)
    target_link_options(canis_jni PRIVATE
        "-Wl,-z,max-page-size=16384"
        "-Wl,-z,common-page-size=16384"
        "-Wl,--build-id=sha1"
    )
endif()

find_library(android_log log)
target_link_libraries(canis_jni PRIVATE canis_core ${android_log})
