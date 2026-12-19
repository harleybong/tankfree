# TankFree

Editor em português para o pedal M-VAVE Tank-G v2, para usar no
celular. Interface Android em Kotlin e núcleo em Rust.

Nesta primeira versão o app abre em demonstração, claramente
marcada, com a cadeia de efeitos da prévia aprovada, grade de
presets, biblioteca local com importar e exportar, e o teste de
leitura real do pedal por Bluetooth em Ajustes. Em janela larga,
a partir de 600dp, a interface vira a de tablet: trilho lateral
de navegação, duas colunas na aba Pedal com botões giratórios
maiores e grades largas nas outras abas, em retrato e paisagem.
A detecção é pela largura da janela, não pelo modelo. O teste só lê:
nome e versão, bloco global, preset atual e os 36 presets
guardados. Gravar no pedal ainda não existe e só entra depois da
leitura confirmada no aparelho real, com backup automático antes
e leitura de volta para confirmar.

Sem conta, sem nuvem e sem rastreador. A rede só é usada na
verificação de atualização pelo GitHub, que baixa o APK e abre o
instalador do sistema, e ao abrir o Ko-fi pelo botão nos Ajustes,
se você tocar nele.

## Apoie o projeto

Se o TankFree ajudar no seu som, você pode apoiar o projeto pelo
Ko-fi: https://ko-fi.com/harleynascimento

## Estrutura

- `core/` núcleo Rust: modelo do preset de 21 bytes, quadros de
  leitura Bluetooth com lista fechada de endereços, validação e
  formato local de importação e exportação.
- `android-jni/` ponte JNI entre o Kotlin e o núcleo.
- `android/` app Android em Kotlin.
- `PROTOCOLO.md` evidências do protocolo e fontes abertas.
- `docs/releases/` notas de cada versão publicada.
- `previa/` prévia aprovada da interface.

## Compilar

Testes do núcleo:

```sh
cargo test -p tankfree-core
```

APK pelo Gradle 8.7 instalado, em ambiente com daemon funcionando.
O jar do wrapper não é versionado neste repositório, então use o
Gradle instalado ou gere o wrapper com `gradle wrapper`:

```sh
cd android && gradle assembleRelease
```

APK sem Gradle, padrão usado neste ambiente:

```sh
ANDROID_HOME=... JAVA_HOME=... ANDROID_NDK_HOME=... \
  ./scripts/build-apk-manual.sh 0.1.0 1
```

A chave de assinatura fica fora do repositório, em `.tools/` no
ambiente de build ou nos segredos do CI. Sem ela, o script manual
não gera APK.

Projeto não oficial, sem ligação com a M-VAVE.
