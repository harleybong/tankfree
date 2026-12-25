# Guarda da ponte JNI e das classes do app: o R8 encolhe a
# biblioteca padrão do Kotlin, que é o peso morto do APK, sem
# renomear nada que o núcleo Rust ou o Android chamam pelo nome.
-keep class app.tankfree.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn org.jetbrains.annotations.**
