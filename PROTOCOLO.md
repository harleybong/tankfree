# Protocolo do Tank-G v2: evidências

Notas de interoperabilidade do Tonka, reimplementadas do zero.
Nenhum código de terceiros foi copiado e nenhum material do app
oficial foi redistribuído.

Ordem de fontes, decisão do Harley em 19/12/2026 para este e os
próximos comandos, principalmente escrita: primeiro o
comportamento do app original M-EFCS como referência principal
do protocolo, inspecionado só na parte Bluetooth e protocolo
quando preciso, com autorização dele; depois as fontes abertas
como corroboração e capturas de pedal real; o código é sempre
nosso, reimplementado a partir dos fatos do protocolo. Copiar
código ou assets do original, nunca. Firmware, reparo e
restauração de fábrica continuam fora sempre.

Comportamento do original já documentado a partir da análise do
app oficial e dos registros dele na fonte aberta openvave,
conferido nesta correção: conectar, pedir MTU 517 com MTU
efetivo 247 relatado, pedir prioridade alta de conexão,
descobrir serviços, ligar notificações na ae42 e esperar cerca
de 200 ms; consulta de nome e versão com até 3 tentativas;
ler informações tipo 5 em 0xD0000000 com 32 bytes, bloco
global, preset atual e byte de estado tipo 4 em 0xD0000000;
fila estrita de pedido e resposta, um comando por vez, e
consulta periódica do bloco global a cada cerca de 1 segundo
ocioso, que o Tonka não faz. Para os 36 guardados, o
exportar tudo do original lê a imagem inteira num pedido só,
tipo 4, endereço 0, 758 bytes, com divisão de leitura em
pedaços de no máximo 1015 bytes, ou seja um pedido só; ao
trocar dois presets ele lê cada um sozinho em 2 mais 21 vezes i.
A resposta da imagem tem 773 bytes e atravessa várias
notificações, remontada pelo campo de tamanho. Foi exatamente
essa resposta grande que não fechou no pedal real do Harley na
v0.1.1, mesmo com o pedido byte a byte igual ao documentado,
por isso a v0.1.2 lê cabeçalho e os 36 um a um primeiro, como
o backup da fonte aberta e a leitura individual do original, e
deixa a imagem inteira só como conferência.

## Fontes abertas

1. openvave, de Gustavo Marques, licença MIT.
   https://github.com/gustavolima00/openvave
   Biblioteca e ferramenta em Python que falam com o Tank-G por
   Bluetooth LE. Documenta o canal do fabricante, o formato do
   quadro, o mapa de endereços e o mapa de bytes do preset, com
   capturas de um pedal real em firmware 96 e níveis de confiança
   por afirmação. É a fonte principal da leitura Bluetooth aqui.
2. mefcs-mcp, de Cayo Aguiar, licença MIT.
   https://github.com/cayocan/mefcs-mcp
   Servidor MCP que fala com o Tank-G v2 por USB com o mesmo
   protocolo do app oficial, testado em firmware 098. Corrobora o
   mapa de memória, o registro de 21 bytes e a imagem de 758
   bytes dos 36 presets, igual ao arquivo .atkg.
3. Catálogo altstrument, página do Tank-G e dos dois projetos.
   https://altstrument.org/devices/m-vave-tank-g
   Usado só para localizar as fontes e conferir licenças. O
   Tank-G Control Center citado lá não tem licença clara e o
   código saiu do GitHub, então nada dele foi usado.

## O que está provado nas fontes

- O pedal anuncia Bluetooth LE com nome TANK-Gv2_BLE e também tem
  uma identidade Bluetooth clássica TANK-Gv2 de áudio. O canal de
  edição é o serviço do fabricante ae40, que só aparece depois de
  conectar: escrita sem resposta na característica ae41 e
  notificações na ae42. Há também o serviço padrão BLE-MIDI.
- O pedal é pedido e resposta: não empurra estado sozinho. Aceita
  uma conexão Bluetooth por vez, então o app oficial precisa estar
  fechado.
- Quadro: 00 59, comando, tamanho do corpo em 3 bytes pouco
  significativos primeiro, corpo e soma de verificação invertida
  só do corpo. Consulta de nome e versão é o comando 0x11 com
  corpo vazio. Leitura de memória é o comando 0x23 com corpo tipo,
  endereço de 4 bytes e tamanho de 3 bytes. A resposta de leitura
  repete o prefixo de 8 bytes e traz os dados depois dele.
  Respostas maiores que uma notificação são remontadas pelo campo
  de tamanho. Tudo confirmado em pedal real, firmware 96, no
  openvave.
- Endereços de leitura usados nesta etapa, todos confirmados:
  bloco global tipo 4 em 0x20000000 com 4 bytes (banco navegado,
  banco carregado, slot e modo, base zero), preset atual tipo 4
  em 0x10000000 com 21 bytes, cabeçalho tipo 4 em 0x00000000
  com 2 bytes, cada preset guardado tipo 4 em 2 mais 21 vezes i
  com 21 bytes, imagem dos 36 presets guardados tipo 4 em
  0x00000000 com 758 bytes (cabeçalho a5 5a mais 36 registros
  de 21 bytes), bloco de informações tipo 5 em 0xD0000000 com
  32 bytes e byte de estado tipo 4 em 0xD0000000 com 1 byte.
- Registro do preset, 21 bytes: liga e desliga de amp, mod, delay
  e reverb; gate; tipo de amp de 0 a 8; ganho, agudo, médio,
  grave e volume de 0 a 127; mod fx e velocidade; delay mix e
  tempo; reverb decay e mix; cab IR de 0 a 8, com 0 desligado;
  cor do LED em RGB. Mapa confirmado byte a byte no openvave.
- Mod fx, delay mix e reverb decay são botões com três zonas de
  tipo. O openvave mediu a divisão em blocos de 44, posições de 1
  a 40 e zona morta no fim dos dois primeiros blocos. O mefcs-mcp
  descreve as bases como 0, 43 e 87. Há divergência entre as
  fontes, então o Tonka mostra o rótulo pela divisão medida no
  openvave e trata o assunto como observado, não fechado.

## O que é hipótese ou falta provar

- Firmware do pedal do Harley confirmado no teste real de
  19/12/2026: a consulta respondeu TANK-Gv2_096, o mesmo
  firmware 96 das capturas do openvave. Nome e versão, bloco
  global e preset atual leram. A imagem inteira dos 36 presets,
  uma resposta de 773 bytes em várias notificações, não fechou
  na v0.1.1, que dependia só dela. O pedido da imagem é byte a
  byte o da fonte, então a correção da v0.1.2 segue o backup do
  openvave: cabeçalho de 2 bytes e os 36 presets um a um em
  2 mais 21 vezes i, remontados no núcleo, com a imagem inteira
  só como conferência. Também entraram prioridade alta de
  conexão, espera de 200 ms depois das notificações e as
  leituras de informação tipo 5 e estado tipo 4 da sequência
  documentada. A leitura completa foi confirmada no pedal real
  na v0.1.2, com os 36 lidos um a um. A conferência da imagem
  inteira continua sem responder no pedal dele e é não fatal.
- Nomes de amp e de cab por posição variam entre revisões do
  manual. O Tonka mostra número de tipo e de slot por enquanto,
  sem nome de modelo.
- A conversão do byte de tempo do delay para milissegundos não
  está provada. Na demonstração aparece 320 ms como na prévia
  aprovada. Depois da leitura real, o app mostra o valor cru.
- A leitura completa foi confirmada no pedal real do Harley na
  v0.1.2, preset atual e os 36 batendo com o aparelho, e a
  escrita entrou na v0.2.0 com as evidências abaixo. Falta o
  teste real dele da gravação, começando por gravar sem mudar
  nada ou um parâmetro reversível, com o backup guardado.

## Escrita provada nas fontes, v0.2.0

Comando de escrita 0x22, tipo 4, corpo tipo, endereço de 4
bytes, tamanho de 3 bytes e dados, mesma soma de verificação
invertida só do corpo. A resposta é um ACK de 8 bytes,
00 59 00 01 00 00 00 ff, confirmado em duas sessões do openvave
em firmware 96. Qualquer outra resposta o app original trata
como recusa e limpa a fila. O Tonka só aceita o ACK exato,
conferido no núcleo Rust, e não repete escrita persistente por
conta própria.

Escritas que o núcleo monta, lista fechada, todas com captura
de pedal real firmware 96 no openvave e corroboração do mapa
no mefcs-mcp por USB em firmware 098:

- Bloco de botões do preset atual: 14 bytes, preset 4 a 17, em
  0x10000004. Volátil, é o que o original faz ao mover um
  botão, sem commit. Exemplo da fonte, ganho 90, batendo byte a
  byte no teste do núcleo.
- Chaves de bloco: 1 byte em 0x10000000 mais 0 amp, 1 mod,
  2 delay ou 3 reverb. Volátil, sem commit.
- Cor do LED: 3 bytes em 0x10000012. Volátil.
- Um preset guardado: 21 bytes em 2 mais 21 vezes o slot, slot
  de 0 a 35. Persistente só com o commit. O openvave gravou,
  leu de volta igual, manteve depois de desligar e ligar e
  restaurou pelo backup, em duas sessões.
- Commit: escrita vazia em 0xF0000000, quadro
  00 59 22 08 00 00 04 00 00 00 f0 00 00 00 0b, citado nas duas
  fontes. É o único comando de commit encontrado.
- Seleção de preset: 1 byte 01 em 0xE0000000 mais o slot.
  Depois o original espera 100 ms e relê o preset atual. O
  mefcs-mcp corrobora endereço e valor por USB.

Sequência de salvar do app original, documentada no openvave a
partir do comportamento dele e repetida nas sessões de gravar
da fonte aberta: gravar os 21 bytes no slot, esperar 300 ms,
commit, esperar 100 ms, selecionar o preset. O Tonka soma
a conferência combinada com o Harley: backup automático dos
36 antes da primeira escrita, leitura do slot de volta
comparando byte a byte antes do commit, devolução dos bytes
originais sem commit se divergir, e leitura do bloco global e
do preset atual depois de selecionar. Restaurar ou importar
os 36 grava um preset por vez no mesmo ritmo da leitura, com
leitura de volta de cada um, commit uma vez no fim e
conferência final dos 36. A imagem inteira de 758 bytes
também é escrita provada nas fontes, mas o Tonka prefere um
por vez, que foi o caminho que funcionou no pedal real dele.

Arquivo dos 36: o .atkg é a imagem de 758 bytes, cabeçalho
a5 5a mais 36 registros de 21 bytes, idêntica à área guardada,
provado nas duas fontes. Exportar e importar esse formato
entrou na v0.2.0, com validação de todos os presets no núcleo
antes de qualquer gravação.

Fora da lista, nunca montados: apagar 0x21, tipo 6, bloco
global, preset atual inteiro de uma vez, modelos de amp e cab
como arquivo, firmware, reparo e restauração de fábrica.

## Bypass, loopback, nomes e .tkg, v1.0.0

Bypass geral e loopback entraram na lista fechada com as
evidências da fonte aberta em pedal real firmware 96, duas
sessões cada: bypass é um byte 01 em 0xE1000000 mais o slot
carregado, conferido com slot global ff e buffer zerado, e
sair é selecionar o preset de novo. Loopback é o byte de
estado em 0xD0000000 tipo 4, 01 ligado e 00 desligado, relido
para conferir, sem commit, e o estado se mantém desligando e
ligando o pedal. Quadros batendo com os trechos citados na
fonte estão nos testes do núcleo.

Nomes dos 9 amps e 8 cabs vêm do manual que acompanha o pedal
de firmware 96, documentados na fonte aberta com confiança
documentada, não conferidos ouvindo posição por posição.
Por isso a tela mostra número e nome juntos e avisa que a
conferência no pedal está pendente. Tipos de Mod, Delay e
Reverb seguem as zonas já observadas. Um slot de cab com IR
importado mantém o número, mas pode não ser mais o nome de
fábrica.

Arquivo .tkg de um preset só são os 21 bytes crus do registro,
sem invólucro, como nos arquivos compartilhados do app
original. Importar valida no núcleo antes de guardar na
biblioteca, exportar valida antes de escrever o arquivo.
Trocar dois presets de lugar e copiar entre slots usam o
caminho já provado dos 36, backup antes, um por vez com
leitura de volta, commit e conferência final, como o app
original faz ao trocar, lendo e regravando os slots.

## Trava no código

O núcleo Rust só monta quadros de consulta, leitura e escrita
das listas fechadas acima. Qualquer outro tipo, endereço,
tamanho, slot ou preset fora da faixa é recusado antes de
chegar ao Bluetooth. Não existe escrita genérica neste código.
Firmware, reparo e restauração de fábrica ficam fora sempre.

## Modelos de cab e amp, v2.6.0

Investigação de fonte em 26/12/2026, depois da correção dele:
enviar ao pedal dá, ele usava no app original. Fontes abertas
estudadas sem copiar código: mefcs-mcp, MIT, testado por USB
em firmware 098, e openvave, MIT, Bluetooth em firmware 96,
mais manual e relatos do app original no firmware 96 com
abas CAB, AMP e Community, Load CAB File to List, Save to
Device e CAB Level em 50.

Envio de IR implementado com essa prova combinada: mesmo
quadro Bluetooth já provado no firmware 96, espaço de
modelos tipo 5, buffer CAB de 4096 bytes em 0x2000, blocos
de 1015 bytes com ACK exato de cada bloco, carregar na
cadeia ao vivo em 0xA0000000 com 02 e guardar no slot em
0xF0000100 mais slot menos um, com 00, slots de 1 a 8.
Buffer: CAB\0 mais 14 zeros, byte 18 em 01, byte 19 com o
nível de 0 a 100, amostras mono int24 little endian a
44,1 kHz desde o offset 20, no máximo 1358, truncamento
com fade de 64 e aviso, resto em zeros. Estéreo vira mono
pela média e outra taxa é reamostrada para 44,1 kHz.
Cancelar para entre blocos, antes de guardar no slot.
Backup dos 36 presets antes, aviso de sobrescrita nomeando
arquivo e slot. Não há leitura de volta conhecida do IR
antigo do slot, então ele não volta pelo Tonka, e a tela
diz isso antes de enviar.

Amp não envia ainda, com o motivo exato: o firmware 96
aceita AM2 e AM3, AM4 exige firmware 97 e NAM A2 é caminho
do firmware 098. O mapa do arquivo AM2 ou AM3, cerca de
6 KB com cabeçalho de nível e ganho, para o buffer de amp
de 8192 bytes do espaço 5 não está provado em fonte aberta,
nem a transformação do cabeçalho. Sem essa prova, escrever
seria chute e pode deixar o slot mudo. Importar, validar e
guardar neste aparelho entrou, com compatibilidade honesta
por formato. Firmware, reparo e restauração de fábrica
seguem fora sempre.
