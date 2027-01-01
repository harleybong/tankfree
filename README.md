# Tonka

Editor para o pedal M-VAVE Tank-G v2, para usar no celular,
em português, inglês e espanhol. Interface Android em Kotlin e
núcleo em Rust.

Os três idiomas cobrem toda a interface, diálogos, avisos e o
diagnóstico. Por padrão o app segue o idioma do sistema, e em
Ajustes, seção Idioma, dá para fixar Sistema, Português,
English ou Español. A escolha fica guardada neste aparelho e
vale na hora, sem perder a conexão com o pedal. Datas e
números acompanham o idioma. Nomes de amp e cab, Tank-G e
Ko-fi ficam como são. As chaves dos três idiomas são conferidas
por `scripts/check-i18n.py` antes de subir código.

Toda operação com o pedal passa por uma fila única, um comando
por vez: pedido novo espera a vez em vez de ser recusado,
toque repetido não duplica salvar nem trocar, e queda de
conexão cancela o que estava esperando com aviso honesto.

O Tonka se chamava TankFree até a versão 1.0.7. O pacote, a
assinatura e os dados guardados continuam os mesmos, então a
atualização instala por cima sem perder nada. O repositório
continua harleybong/tankfree por enquanto.

São duas interfaces, escolha em Ajustes guardada neste
aparelho, trocando na hora sem perder estado nem conexão. O
padrão inicial é o Palco limpo, que abre claro: cinza quente
arejado, cartões planos, botões minimalistas grandes e
vermelho vivo como único destaque. A outra é a Focada: preto
e vermelho contido, cadeia em linha, um bloco em foco por vez
e Salvar e Desfazer só quando há alteração. As duas têm
claro, escuro e preto OLED, parâmetros completos retráteis
com estado lembrado, barra inteligente animada, desconectado
Conectar, Afinador e Ajustes, conectado Pedal, Presets,
Biblioteca, Afinador e Ajustes, e X visível em todo diálogo.
As direções aprovadas estão em `DESIGN.md` e nas prévias
`previa/previa-tonka-c-palco-limpo.html`,
`previa/previa-tonka-f-focada.html` e
`previa/previa-tonka-afinador-aba.html`. Atalhos por função,
pedal, guitarra e presets nos três idiomas, acompanham o app
para a busca do aparelho, sem promessa de indexação.

Sem pedal conectado e sem leitura anterior, a tela inicial
mostra o pedal desenhado e "Nenhum pedal conectado", sem
preset inventado. Com leitura
anterior, mostra o último preset lido marcado como memória,
com a data e a cadeia apagada. A demonstração só abre pelo
botão "Ver demonstração" em Ajustes, claramente marcada. A
biblioteca local com importar e exportar funciona sem o pedal.
Conectar e ler são um fluxo só: o último pedal fica guardado
só neste aparelho e, ao abrir o app, ele reconecta e lê o
preset atual e os 36 sozinho, por tempo limitado, com botão
Reconectar direto na tela Pedal e opção de desligar em
Ajustes, seção Conexão. O botão de reler em Ajustes é só
diagnóstico, nunca etapa obrigatória. Em janela larga,
a partir de 600dp, a interface vira a de tablet: trilho lateral
de navegação, duas colunas na aba Pedal com botões giratórios
maiores e grades largas nas outras abas, em retrato e paisagem.
A detecção é pela largura da janela, não pelo modelo. A leitura
traz nome e versão, bloco global, preset atual, cabeçalho e os
36 presets guardados um a um, com o preset atual liberado na
tela assim que lê e a imagem inteira só como conferência no
diagnóstico manual, e foi confirmada no pedal real, firmware 96, com
preset atual e os 36 batendo com o aparelho. Se os guardados
fecharem parciais, o preset atual lido continua salvo e a grade
mostra o que leu, com aviso, e gravar fica bloqueado até os 36
lerem completos.

Editar conectado muda o som no pedal na hora e marca o preset
como alterado, com desfazer local. Salvar no pedal, no slot
atual ou em outro da grade, guarda antes um backup automático
dos 36 presets na biblioteca, com data, grava um preset por
vez, lê de volta comparando byte a byte e só então faz o
commit e seleciona o preset gravado, na sequência provada nas
fontes abertas. Tocar num preset da grade troca de verdade no
pedal e relê o preset atual. A biblioteca grava um preset
guardado num slot do pedal pelo mesmo caminho, restaura um
backup dos 36 e exporta e importa o arquivo .atkg de 36
presets, o mesmo formato de compartilhar do app original.
A gravação foi confirmada no pedal real. A tela do pedal tem
os parâmetros completos retráteis, ganho, agudo, médio, grave, volume,
velocidade do Mod, mix do Delay e mix do Reverb, com nomes de
amp e cab do manual do firmware 96, cor do LED por preset,
bypass geral e loopback pelo app. Na grade, segurar um preset
troca de lugar, copia para outro slot, renomeia neste aparelho
e exporta um preset só em .tkg, o arquivo de 21 bytes do app
original, que também importa. Nomes locais ficam só neste
aparelho, o pedal não guarda nome. O diagnóstico nos
Ajustes é compacto: resumo curto com estado, pedal, firmware,
última leitura com o tempo que ela levou e última gravação,
detalhe recolhível com
linhas curtas agrupadas por etapa, no máximo as últimas 200
guardadas só neste aparelho, e botões para copiar e limpar,
limpar apaga de verdade da tela e do aparelho. Se o app cair,
a queda Java ou Kotlin fica guardada neste aparelho com versão,
hora, última etapa, etapas recentes e pilha completa, e na
abertura seguinte dá para copiar o diagnóstico da queda ou
limpar, também pelo diagnóstico dos Ajustes. Firmware,
reparo e restauração de fábrica ficam fora sempre.

O afinador tem aba própria nas duas interfaces, com ou sem
pedal conectado: nota, frequência, cents, medidor e cordas
alvo, com o mesmo algoritmo do Toma. As opções são cromático,
Padrão, meio tom abaixo, um tom
abaixo, Drop D, DADGAD e Open G, com a escolha guardada neste
aparelho. A referência A4 ajusta de 400 a 480 Hz e também fica
guardada. A corda alvo é automática, e tocar numa corda fixa
o alvo até tocar de novo. Ele escuta só pelo microfone
interno do celular, nunca por fone, pedal Bluetooth ou USB, e
se o microfone interno estiver indisponível mostra o erro sem
capturar, sem reserva para outro microfone. A permissão é
pedida só ao entrar na aba, sair da aba, voltar ou ir para o
fundo para o microfone na hora, nada é gravado e nada é
enviado. Sem som, nenhuma nota é inventada.

Na Biblioteca, cada preset pode ter etiquetas e notas, com
busca por nome, etiqueta ou nota sem acento. Comparar mostra
as diferenças parâmetro a parâmetro entre dois presets.
Guardar com o mesmo nome atualiza o preset e mantém a versão
anterior no histórico, restaurável na biblioteca. Compartilhar
gera um link tonka://preset que outro Tonka abre e guarda na
biblioteca. Setlists guardam a ordem dos presets do pedal
para a apresentação e trocam de preset com o pedal conectado.
Nada disso escreve no pedal por conta própria.

Na Biblioteca, Comunidade e arquivos abre a comunidade oficial
no navegador, sem guardar senha, e importa IR .wav e amp
validando formato, tamanho, taxa, duração e canais neste
aparelho. Enviar IR a um dos oito slots de cab pede slot e
nível, avisa a sobrescrita nomeando arquivo e slot, guarda
backup dos 36 presets antes e envia em blocos com cada bloco
confirmado pelo pedal, com progresso e cancelar. O amp ainda
não envia: falta a prova do mapa do arquivo AM2 ou AM3 do
firmware 96 para o buffer de amp do pedal, e a tela diz esse
motivo. AM4 exige firmware 97 e NAM é caminho do firmware 098.

Sem conta, sem nuvem e sem rastreador. A rede só é usada na
verificação de atualização pelo GitHub, que baixa o APK e abre o
instalador do sistema, ao abrir a comunidade pelo botão na
Biblioteca e ao abrir o Ko-fi pelo botão nos Ajustes, se você
tocar neles.

## Apoie o projeto

Se o Tonka ajudar no seu som, você pode apoiar o projeto pelo
Ko-fi: https://ko-fi.com/harleynascimento

## Estrutura

- `core/` núcleo Rust: modelo do preset de 21 bytes, quadros de
  leitura e escrita Bluetooth com lista fechada de endereços,
  validação e formato local de importação e exportação.
- `android-jni/` ponte JNI entre o Kotlin e o núcleo.
- `android/` app Android em Kotlin.
- `PROTOCOLO.md` evidências do protocolo e fontes abertas.
- `docs/releases/` notas de cada versão publicada.
- `previa/` prévias aprovadas das duas interfaces.
- `DESIGN.md` direções aprovadas, cores, medidas e movimento.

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
  ./scripts/build-apk-manual.sh 2.7.1 26
```

A chave de assinatura fica fora do repositório, em `.tools/` no
ambiente de build ou nos segredos do CI. Sem ela, o script manual
não gera APK.

Projeto não oficial, sem ligação com a M-VAVE.
