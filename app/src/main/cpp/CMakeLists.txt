cmake_minimum_required(VERSION 3.22.1)
project("mongoia" C)

add_library(mongoia SHARED renderer.c)

target_link_libraries(mongoia
        GLESv2
        EGL
        log
        m)
