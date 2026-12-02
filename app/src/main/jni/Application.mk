APP_STL := c++_static
# Match release abiFilters (ARM-only). x86_64 only needed via -PemulatorAbi.
APP_ABI := armeabi-v7a arm64-v8a
# 16 KB page alignment is forced via -Wl,-z,max-page-size=16384 in Android.mk
# (arm64 gets it by default on r28; armeabi-v7a needs the explicit flag).
