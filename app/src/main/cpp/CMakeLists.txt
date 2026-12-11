cmake_minimum_required(VERSION 3.22.1)
project(amx C)

set(CMAKE_C_STANDARD 11)

# dsp_core.c is Audiomaxxer's realtime engine, copied unchanged from the iOS app.
add_library(amx SHARED dsp_core.c amx_design.c amx_host.c amx_jni.c)
target_link_libraries(amx aaudio log m)
