# LibreHU: R8 shrinks and optimises without renaming (readable logcat stack traces).
-dontobfuscate

# Every native method (RegisterNatives / JNI lookups by name).
-keepclasseswithmembers,includedescriptorclasses class * {
    native <methods>;
}
