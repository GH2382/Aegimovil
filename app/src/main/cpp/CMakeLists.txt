cmake_minimum_required(VERSION 3.22.1)
project(aegi_mobile_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(aegi_native SHARED
    aegi_core.cpp
    aegi_jni.cpp
)
target_include_directories(aegi_native PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_options(aegi_native PRIVATE -Wall -Wextra -Wpedantic)

if(NOT ANDROID)
    find_package(JNI REQUIRED)
    target_include_directories(aegi_native PRIVATE ${JNI_INCLUDE_DIRS})
    include(CTest)
    if(BUILD_TESTING)
        add_executable(aegi_core_tests aegi_core.cpp aegi_core_test.cpp)
        target_include_directories(aegi_core_tests PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
        add_test(NAME aegi_core_tests COMMAND aegi_core_tests)
    endif()
endif()
