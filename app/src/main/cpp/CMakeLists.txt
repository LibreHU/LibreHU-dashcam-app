cmake_minimum_required(VERSION 3.22.1)
project(dashcam_uvc C)

add_library(dashcam_uvc SHARED dashcam_uvc.c)
target_compile_options(dashcam_uvc PRIVATE -Wall -Wextra -Werror)
target_link_libraries(dashcam_uvc log jnigraphics)
