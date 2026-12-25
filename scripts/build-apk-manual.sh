#!/usr/bin/env bash
# Monta o APK sem Gradle, para ambientes onde o daemon do Gradle
# não completa a conversa. Mesmo padrão do Farol. Requer SDK 34,
# JDK 17 ou 21 com alvo 17, NDK e os jars do Kotlin em
# .tools/kotlin-cache. O D8 do SDK 34 recusa class file acima
# do Java 17, por isso javac e Kotlin miram 17 sempre.
# Uso: ANDROID_HOME=... JAVA_HOME=... ANDROID_NDK_HOME=... \
#      ./scripts/build-apk-manual.sh 2.5.0 18
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:?defina ANDROID_HOME}"
JDK="${JAVA_HOME:?defina JAVA_HOME}"
CACHE="${KOTLIN_CACHE:-.tools/kotlin-cache}"
VERSAO="${1:-2.5.0}"
CODIGO="${2:-18}"
BT="$SDK/build-tools/34.0.0"
KC=$(find "$CACHE" -name "kotlin-compiler-embeddable-2.0.20.jar" | head -1)
KS=$(find "$CACHE" -name "kotlin-stdlib-2.0.20.jar" | head -1)
TR=$(find "$CACHE" -name "trove4j*.jar" | head -1)
AN=$(find "$CACHE" -name "annotations-13*.jar" | head -1)
CO=$(find "$CACHE" -name "kotlinx-coroutines-core-jvm-*.jar" | head -1)
export PATH="$HOME/.cargo/bin:$PATH"
if [ "${TONKA_SKIP_RUST:-0}" = "1" ] && [ -f android/app/src/main/jniLibs/arm64-v8a/libtankfree.so ]; then
  echo "Rust reaproveitado de jniLibs (TONKA_SKIP_RUST=1)."
else
  cargo ndk -t arm64-v8a -o android/app/src/main/jniLibs build --release -p tankfree-android
fi
WORK=$(mktemp -d)
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/res" "$WORK/gen/app/tankfree"
sed 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="app.tankfree">|' android/app/src/main/AndroidManifest.xml > "$WORK/AndroidManifest.xml"
"$BT/aapt2" compile --dir android/app/src/main/res -o "$WORK/res/res.zip"
"$BT/aapt2" link -o "$WORK/base.apk" -I "$SDK/platforms/android-34/android.jar" --manifest "$WORK/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 34 --version-code "$CODIGO" --version-name "$VERSAO" --java "$WORK/gen" "$WORK/res/res.zip"
cat > "$WORK/gen/app/tankfree/BuildConfig.java" <<EOF
package app.tankfree;
public final class BuildConfig {
    public static final boolean DEBUG = false;
    public static final String APPLICATION_ID = "app.tankfree";
    public static final String BUILD_TYPE = "release";
    public static final int VERSION_CODE = $CODIGO;
    public static final String VERSION_NAME = "$VERSAO";
}
EOF
"$JDK/bin/javac" -encoding UTF-8 --release 17 -cp "$SDK/platforms/android-34/android.jar" -d "$WORK/classes" "$WORK"/gen/app/tankfree/*.java
"$JDK/bin/java" -cp "$KC:$KS:$TR:$AN:$CO" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -jvm-target 17 -classpath "$SDK/platforms/android-34/android.jar:$KS:$WORK/classes" -d "$WORK/classes" android/app/src/main/java/app/tankfree/*.kt
(cd "$WORK/classes" && zip -qr "$WORK/classes.jar" .)
# R8 no lugar do D8: encolhe a biblioteca padrão do Kotlin com
# as guardas de proguard-rules.pro, que preservam as classes do
# app e os métodos nativos da ponte JNI pelo nome.
"$JDK/bin/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 --release --lib "$SDK/platforms/android-34/android.jar" --min-api 26 --pg-conf android/app/proguard-rules.pro --output "$WORK/dex" "$WORK/classes.jar" "$KS"
cp "$WORK/base.apk" "$WORK/unsigned.apk"
(cd "$WORK/dex" && zip -q "$WORK/unsigned.apk" classes.dex)
mkdir -p "$WORK/lib/arm64-v8a"
cp android/app/src/main/jniLibs/arm64-v8a/libtankfree.so "$WORK/lib/arm64-v8a/"
(cd "$WORK" && zip -q unsigned.apk lib/arm64-v8a/libtankfree.so)
# Baseline Profile dos caminhos de abertura: o profgen compila
# as regras de baseline-prof.txt contra o APK já montado e o
# perfil binário entra em assets/dexopt, onde o Android compila
# na instalação. Sem profgen no SDK, o APK sai sem perfil e o
# aviso fica no log, nunca em silêncio.
PROFGEN="$SDK/cmdline-tools/latest/bin/profgen"
if [ -x "$PROFGEN" ] && [ -f android/app/src/main/baseline-prof.txt ]; then
  mkdir -p "$WORK/assets/dexopt"
  "$PROFGEN" bin --apk "$WORK/unsigned.apk" \
    --output "$WORK/assets/dexopt/baseline.prof" \
    --output-meta "$WORK/assets/dexopt/baseline.profm" \
    android/app/src/main/baseline-prof.txt
  (cd "$WORK" && zip -q unsigned.apk assets/dexopt/baseline.prof assets/dexopt/baseline.profm)
  echo "Baseline Profile incluído: $(stat -c%s "$WORK/assets/dexopt/baseline.prof") bytes"
else
  echo "Aviso: profgen ou baseline-prof.txt ausente, APK sem Baseline Profile." >&2
fi
"$BT/zipalign" -f -p 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
mkdir -p entrega .tools
# Assinatura definitiva própria em .tools, fora do Git. O arquivo
# de senha tem a mesma senha em duas linhas, uma para a loja e
# outra para a chave, porque o apksigner lê o arquivo em sequência.
CHAVE="${TANKFREE_KEYSTORE:-.tools/tankfree-release.keystore}"
SENHA_ARQUIVO="${TANKFREE_KEYSTORE_PASS_FILE:-.tools/tankfree-release.pass}"
APELIDO="${TANKFREE_KEY_ALIAS:-tankfree}"
if [ -f "$CHAVE" ] && [ -f "$SENHA_ARQUIVO" ]; then
  SAIDA="entrega/tonka-$VERSAO.apk"
  "$BT/apksigner" sign --ks "$CHAVE" --ks-key-alias "$APELIDO" \
    --ks-pass "file:$SENHA_ARQUIVO" --key-pass "file:$SENHA_ARQUIVO" \
    --out "$SAIDA" "$WORK/aligned.apk"
else
  echo "Chave de assinatura não encontrada em .tools. APK não gerado." >&2
  exit 1
fi
rm -f entrega/*.idsig
"$BT/apksigner" verify "$SAIDA"
echo "APK pronto: $SAIDA"
