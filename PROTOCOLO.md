# Protocolo do Tank-G v2: evidências

Notas de interoperabilidade do TankFree, reimplementadas do zero.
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
ocioso, que o TankFree não faz. Para os 36 guardados, o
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
  fontes, então o TankFree mostra o rótulo pela divisão medida no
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
  documentada. Falta confirmar a leitura completa no aparelho.
- Nomes de amp e de cab por posição variam entre revisões do
  manual. O TankFree mostra número de tipo e de slot por enquanto,
  sem nome de modelo.
- A conversão do byte de tempo do delay para milissegundos não
  está provada. Na demonstração aparece 320 ms como na prévia
  aprovada. Depois da leitura real, o app mostra o valor cru.
- Escrita de preset, seleção de preset e commit estão descritos
  nas fontes, mas ficam fora desta etapa por decisão de segurança.
  Só entram depois da leitura confirmada no pedal real, com
  backup automático antes, lista de endereços permitidos e
  leitura de volta para confirmar.

## Trava no código

O núcleo Rust só monta quadros de consulta e de leitura, e a
leitura só aceita a lista fechada de tipo, endereço e tamanho
acima. Qualquer outro pedido é recusado antes de chegar ao
Bluetooth. Não existe comando de escrita no pedal neste código.
Firmware, reparo e restauração de fábrica ficam fora sempre.
