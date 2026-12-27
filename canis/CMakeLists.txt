cmake_minimum_required(VERSION 3.16)
project(canis_runtime_tests LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 11)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(canis_core STATIC
    src/buddy_runtime.cpp
    src/durable_memory.cpp
    src/entropy.cpp
    src/auth_transport.cpp
)
target_include_directories(canis_core PUBLIC include)
target_compile_features(canis_core PUBLIC cxx_std_11)

include(CTest)
if(BUILD_TESTING)
    add_executable(canis_buddy_runtime_tests tests/buddy_runtime_tests.cpp)
    target_link_libraries(canis_buddy_runtime_tests PRIVATE canis_core)
    add_test(NAME canis_buddy_runtime_tests COMMAND canis_buddy_runtime_tests)

    add_executable(canis_auth_transport_tests tests/auth_transport_tests.cpp)
    target_link_libraries(canis_auth_transport_tests PRIVATE canis_core)
    add_test(NAME canis_auth_transport_tests COMMAND canis_auth_transport_tests)

    add_executable(canis_durable_memory_tests tests/durable_memory_tests.cpp)
    target_link_libraries(canis_durable_memory_tests PRIVATE canis_core)
    add_test(NAME canis_durable_memory_tests COMMAND canis_durable_memory_tests)
endif()
