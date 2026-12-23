cmake_minimum_required(VERSION 3.22)
project(tomenet_compose C CXX)

if(NOT DEFINED TOMENET_REPO_ROOT)
    get_filename_component(TOMENET_REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
endif()

if(NOT DEFINED TOLUA_OUT_DIR)
    message(FATAL_ERROR "TOLUA_OUT_DIR must be passed from Gradle")
endif()

if(NOT DEFINED JDK_INCLUDE_DIR)
    message(FATAL_ERROR "JDK_INCLUDE_DIR must be passed from Gradle")
endif()

set(TOMENET_SRC "${TOMENET_REPO_ROOT}/src")
set(SHARED_CPP_DIR "${TOMENET_REPO_ROOT}/compose/shared/src/main/cpp")

set(COMMON_SRCS
    "${TOMENET_SRC}/common/z-util.c"
    "${TOMENET_SRC}/common/z-virt.c"
    "${TOMENET_SRC}/common/z-form.c"
    "${TOMENET_SRC}/common/z-rand.c"
    "${TOMENET_SRC}/common/sockbuf.c"
    "${TOMENET_SRC}/common/common.c"
    "${TOMENET_SRC}/common/files.c"
    "${TOMENET_SRC}/common/SFMT.c"
    "${TOMENET_SRC}/common/tables.c"
    "${TOMENET_SRC}/common/md5.c"
)

set(CLIENT_SRCS
    "${TOMENET_SRC}/client/z-term.c"
    "${TOMENET_SRC}/client/c-util.c"
    "${TOMENET_SRC}/client/c-cmd.c"
    "${TOMENET_SRC}/client/c-inven.c"
    "${TOMENET_SRC}/client/c-files.c"
    "${TOMENET_SRC}/client/c-tables.c"
    "${TOMENET_SRC}/client/c-store.c"
    "${TOMENET_SRC}/client/c-init.c"
    "${TOMENET_SRC}/client/variable.c"
    "${TOMENET_SRC}/client/nclient.c"
    "${TOMENET_SRC}/client/c-birth.c"
    "${TOMENET_SRC}/client/c-xtra1.c"
    "${TOMENET_SRC}/client/c-xtra2.c"
    "${TOMENET_SRC}/client/c-spell.c"
    "${TOMENET_SRC}/client/client.c"
    "${TOMENET_SRC}/client/skills.c"
    "${TOMENET_SRC}/client/snd-sdl.c"
    "${TOMENET_SRC}/client/graphics_common.c"
    "${TOMENET_SRC}/client/c-script.c"
    "${TOMENET_SRC}/client/lua_bind.c"
)

set(TOLUA_GEN_SRCS
    "${TOLUA_OUT_DIR}/w_play.c"
    "${TOLUA_OUT_DIR}/w_util.c"
    "${TOLUA_OUT_DIR}/w_spells.c"
)

set(LUA_RUNTIME_SRCS
    "${TOMENET_SRC}/server/lua/lapi.c"
    "${TOMENET_SRC}/server/lua/lcode.c"
    "${TOMENET_SRC}/server/lua/ldebug.c"
    "${TOMENET_SRC}/server/lua/ldo.c"
    "${TOMENET_SRC}/server/lua/lfunc.c"
    "${TOMENET_SRC}/server/lua/lgc.c"
    "${TOMENET_SRC}/server/lua/llex.c"
    "${TOMENET_SRC}/server/lua/lmem.c"
    "${TOMENET_SRC}/server/lua/lobject.c"
    "${TOMENET_SRC}/server/lua/lparser.c"
    "${TOMENET_SRC}/server/lua/lstate.c"
    "${TOMENET_SRC}/server/lua/lstring.c"
    "${TOMENET_SRC}/server/lua/ltable.c"
    "${TOMENET_SRC}/server/lua/ltests.c"
    "${TOMENET_SRC}/server/lua/ltm.c"
    "${TOMENET_SRC}/server/lua/lundump.c"
    "${TOMENET_SRC}/server/lua/lvm.c"
    "${TOMENET_SRC}/server/lua/lzio.c"
    "${TOMENET_SRC}/server/lua/lauxlib.c"
    "${TOMENET_SRC}/server/lua/lbaselib.c"
    "${TOMENET_SRC}/server/lua/ldblib.c"
    "${TOMENET_SRC}/server/lua/liolib.c"
    "${TOMENET_SRC}/server/lua/lstrlib.c"
    "${TOMENET_SRC}/server/lua/lmathlib.c"
    "${TOMENET_SRC}/server/lua/tolua_lb.c"
    "${TOMENET_SRC}/server/lua/tolua_rg.c"
    "${TOMENET_SRC}/server/lua/tolua_tt.c"
    "${TOMENET_SRC}/server/lua/tolua_tm.c"
    "${TOMENET_SRC}/server/lua/tolua_gp.c"
    "${TOMENET_SRC}/server/lua/tolua_eh.c"
    "${TOMENET_SRC}/server/lua/tolua_bd.c"
)

set(DESKTOP_BRIDGE_SRCS
    "${SHARED_CPP_DIR}/main_jni.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/win32_input.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/net_win32.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/win32_compat.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/win32_regex.cpp"
)

add_library(tomenet_compose SHARED
    ${COMMON_SRCS}
    ${CLIENT_SRCS}
    ${TOLUA_GEN_SRCS}
    ${LUA_RUNTIME_SRCS}
    ${DESKTOP_BRIDGE_SRCS}
)

target_include_directories(tomenet_compose PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/win32_compat"
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${SHARED_CPP_DIR}"
    "${JDK_INCLUDE_DIR}"
    "${JDK_INCLUDE_DIR}/win32"
    "${TOMENET_SRC}/client"
    "${TOMENET_SRC}/common"
    "${TOMENET_SRC}"
    "${TOMENET_SRC}/server"
    "${TOMENET_SRC}/server/lua"
)

# Note: intentionally do NOT define WIN32 or WINDOWS so upstream compiles the
# clean USE_X11 + client.c path identically to Android, backed by net_win32.c.
target_compile_definitions(tomenet_compose PRIVATE
    CLIENT_SIDE
    USE_X11
    HAS_USLEEP
    MEXP=19937
    ACC32
    _CRT_SECURE_NO_WARNINGS
    _CRT_NONSTDC_NO_DEPRECATE
    _WINSOCK_DEPRECATED_NO_WARNINGS
    WIN32_LEAN_AND_MEAN
    NOMINMAX
)

if(MSVC)
    # Remove CMake's automatic /DWIN32 if present so upstream h-config.h stays on USE_X11
    string(REPLACE "/DWIN32" "" CMAKE_C_FLAGS "${CMAKE_C_FLAGS}")
    string(REPLACE "/D_WINDOWS" "" CMAKE_C_FLAGS "${CMAKE_C_FLAGS}")
    string(REPLACE "/DWIN32" "" CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS}")
    string(REPLACE "/D_WINDOWS" "" CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS}")

    target_compile_options(tomenet_compose PRIVATE
        /W0
        $<$<COMPILE_LANGUAGE:C>:/std:c11>
        $<$<COMPILE_LANGUAGE:CXX>:/std:c++17>
        $<$<COMPILE_LANGUAGE:CXX>:/EHsc>
    )
    if(CMAKE_C_COMPILER_ID MATCHES "Clang")
        target_compile_options(tomenet_compose PRIVATE
            $<$<COMPILE_LANGUAGE:C>:-Wno-everything>
            $<$<COMPILE_LANGUAGE:C>:-fsigned-char>
        )
    endif()

    set(UPSTREAM_C_SRCS ${COMMON_SRCS} ${CLIENT_SRCS} ${TOLUA_GEN_SRCS} ${LUA_RUNTIME_SRCS})
    set_source_files_properties(${UPSTREAM_C_SRCS} PROPERTIES
        COMPILE_OPTIONS "/FI${CMAKE_CURRENT_SOURCE_DIR}/win32_force_include.h"
    )
    set_source_files_properties("${TOMENET_SRC}/client/client.c" PROPERTIES
        COMPILE_OPTIONS "/FI${CMAKE_CURRENT_SOURCE_DIR}/win32_force_include.h;/Dmain=tomenet_client_main"
    )
    set_source_files_properties("${TOMENET_SRC}/common/sockbuf.c" PROPERTIES
        COMPILE_OPTIONS "/FI${CMAKE_CURRENT_SOURCE_DIR}/win32_force_include.h;/D__STDC__=1"
    )
endif()

target_link_libraries(tomenet_compose PRIVATE ws2_32)
