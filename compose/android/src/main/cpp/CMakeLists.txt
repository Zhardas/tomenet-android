cmake_minimum_required(VERSION 3.22.1)
project(tomenet_compose C)

if(NOT DEFINED TOMENET_REPO_ROOT)
    get_filename_component(TOMENET_REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
endif()

if(NOT DEFINED TOLUA_OUT_DIR)
    message(FATAL_ERROR "TOLUA_OUT_DIR must be passed from Gradle")
endif()

set(TOMENET_SRC "${TOMENET_REPO_ROOT}/src")
set(SHARED_CPP_DIR "${TOMENET_REPO_ROOT}/compose/shared/src/main/cpp")

set(COMMON_SRCS
    "${TOMENET_SRC}/common/z-util.c"
    "${TOMENET_SRC}/common/z-virt.c"
    "${TOMENET_SRC}/common/z-form.c"
    "${TOMENET_SRC}/common/z-rand.c"
    "${TOMENET_SRC}/common/net-unix.c"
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

set(ANDROID_BRIDGE_SRCS
    "${SHARED_CPP_DIR}/main_jni.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/posix_input.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/android_syswrap.c"
)

add_library(tomenet_compose SHARED
    ${COMMON_SRCS}
    ${CLIENT_SRCS}
    ${TOLUA_GEN_SRCS}
    ${LUA_RUNTIME_SRCS}
    ${ANDROID_BRIDGE_SRCS}
)

target_include_directories(tomenet_compose PRIVATE
    "${TOMENET_SRC}/client"
    "${TOMENET_SRC}/common"
    "${TOMENET_SRC}"
    "${TOMENET_SRC}/server"
    "${TOMENET_SRC}/server/lua"
    "${SHARED_CPP_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}"
)

target_compile_definitions(tomenet_compose PRIVATE
    CLIENT_SIDE
    USE_X11
    ANDROID
    MEXP=19937
    _DEFAULT_SOURCE
    _XOPEN_SOURCE=700
    _BSD_SOURCE
    ACC32
)

if(CMAKE_SIZEOF_VOID_P EQUAL 8)
    target_compile_definitions(tomenet_compose PRIVATE L64)
endif()

target_compile_options(tomenet_compose PRIVATE
    -std=c99
    -fsigned-char
    -Wno-macro-redefined
    -Wno-format-security
    -Wno-pointer-sign
    -Wno-unused-function
    -Wno-unused-variable
    -Wno-unused-but-set-variable
    -Wno-incompatible-pointer-types-discards-qualifiers
    -Wno-deprecated-declarations
)

# Rename main() ONLY in upstream src/client/client.c without modifying the file
set_source_files_properties("${TOMENET_SRC}/client/client.c" PROPERTIES
    COMPILE_OPTIONS "-Dmain=tomenet_client_main"
)

target_link_options(tomenet_compose PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--wrap=exit
    -Wl,--wrap=system
    -Wl,--wrap=getifaddrs
    -Wl,--wrap=freeifaddrs
)

find_library(log-lib log)
target_link_libraries(tomenet_compose PRIVATE ${log-lib} m)
