cmake_minimum_required(VERSION 3.22)
project(caramelclient LANGUAGES CXX)

set(CMAKE_BUILD_TYPE RelWithDebInfo CACHE STRING "Build type" FORCE)
set(BUILD_SHARED_LIBS ON CACHE BOOL "Build shared libraries" FORCE)

if(ANDROID)
    set(CMAKE_POSITION_INDEPENDENT_CODE ON)
    add_link_options("-Wl,-z,max-page-size=16384")
endif()

add_subdirectory(sweetloader)
# RustyLoader is a second, independent preloader built from its own submodule. It is given a
# distinct target/output name so both libraries ship in one APK; the launcher loads the one
# the user selected. Its CMakeLists honours SWEETLOADER_LIBRARY_NAME for exactly this case.
set(SWEETLOADER_LIBRARY_NAME rustyloader)
add_subdirectory(rustyloader)
unset(SWEETLOADER_LIBRARY_NAME)
add_subdirectory(libHttpClient/Build/libHttpClient.Android)
