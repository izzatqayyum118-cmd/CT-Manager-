cmake_minimum_required(VERSION 3.22.1)
project("ctnative")

add_library(
    ctnative
    SHARED
    native-lib.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    ctnative
    ${log-lib}
)
