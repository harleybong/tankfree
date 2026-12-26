---
app: Tonka
versao: 2.6.1
padrao_inicial: palco-limpo-claro
interfaces:
  palco-limpo:
    previa: previa/previa-tonka-c-palco-limpo.html
    claro: {fundo: "#F4F2EF", cartao: "#FFFFFF", linha: "#E3DED6", texto: "#26221F", secundario: "#6F6A61", apagado: "#756E63", vermelho: "#E0232E"}
    escuro: {fundo: "#242220", cartao: "#2E2C29", cartao2: "#33312D", linha: "#45423D", texto: "#F5F2EE", secundario: "#C4BEB4", apagado: "#A39B8E", vermelho: "#E0232E"}
    oled: {fundo: "#000000", cartao: "#050505", linha: "#333333", texto: "#FFFFFF", secundario: "#D6D6D6", apagado: "#ABABAB", vermelho: "#E0232E"}
  focada:
    previa: previa/previa-tonka-f-focada.html
    escuro: {fundo: "#141114", brilho: "#2A1214", cartao: "#211B20", linha: "#332A31", texto: "#FFF5F5", secundario: "#B8A8AD", apagado: "#A08B91", vermelho: "#E63946"}
    claro: {fundo: "#F6F2F2", brilho: "#F3E2E2", cartao: "#FFFFFF", linha: "#E3D8D8", texto: "#221418", secundario: "#6E5A60", apagado: "#8A757C", vermelho: "#D92B3A"}
    oled: {fundo: "#000000", cartao: "#000000", linha: "#2C2C2C", texto: "#FFFFFF", secundario: "#C9C9C9", apagado: "#ABABAB", vermelho: "#E63946"}
tipografia: {fonte: sistema, nome_app_palco: 30, nome_app_focada: 21, preset_focada: 34, preset_focada_tablet: 42, secao: 13, corpo: 14.5}
espacamento: {lateral_palco: 22, lateral_focada: 30, lateral_tablet_palco: 28, lateral_tablet_focada: 36, respiro_barra: 128}
raio: {cartao: 20, bloco: 20, botao_palco: 999, botao_focada: 16, folha: 24, slot: 18}
movimento: {troca_aba_ms: 320, item_barra_ms: 500, parametros_ms: 380, curva: suave}
alvo_toque_minimo_dp: 48
---

# Tonka, direções aprovadas

Duas interfaces dentro do app, escolha nos Ajustes guardada
neste aparelho, trocando na hora sem perder estado nem conexão.
Padrão inicial declarado: Palco limpo, abrindo clara. Quem já
tinha modo escuro ou OLED escolhido mantém a escolha.

## Palco limpo, prévia C

Cinza quente arejado, vermelho vivo como único destaque,
cartões planos brancos no claro, botões minimalistas grandes
em pílula. Topo com logo circular vermelho, nome Tonka grande,
subtítulo Editor do Tank-G v2 e pílula de estado com ponto.
Desconectado: pedal branco desenhado com footswitches
vermelhos, título, explicação honesta, Conectar grande, ver o
último preset lido quando houver e abrir a biblioteca.
Conectado: cartão do preset com selo circular do banco e slot,
nome, metadados de amp e cab, faixa de alterado com Desfazer
dentro do cartão. Cadeia de efeitos em grade de três colunas,
bloco com nome, tipo, botão giratório de 84dp, 100dp no
tablet, valor e chave liga e desliga. Parâmetros completos
retráteis em cartão, título, subtítulo e seta, estado lembrado
e aberto por padrão nesta interface. Chips de cor do LED,
bypass geral e loopback USB. Salvar no pedal grande e
Desconectar discreto. Tablet a partir de 600dp: trilho lateral
e duas colunas, preset e cadeia de um lado, parâmetros e ações
do outro.

## Focada, prévia F

Preto e vermelho contido, sem cartão em volta de tudo. Topo só
com ponto de estado e nome. Desconectado: só o pedal em
contorno e o botão Conectar grande, biblioteca como texto
discreto para não perder a função. Conectado sem alteração são
19 elementos contando topo e barra: nome do preset grande,
banco e slot, cadeia em linha com LED e nome dos seis blocos,
um bloco em foco com nome, chave, botão giratório de 196dp,
238dp no tablet, valor grande tocável e parâmetros retráteis
fechados por padrão nesta interface, estado lembrado. Salvar
e Desfazer só aparecem com alteração. Parâmetros abertos
mostram o mesmo conteúdo completo do Palco limpo, incluindo
amp, cab, LED, bypass e loopback, sem inventar parâmetro que
o pedal não tem. Tablet: cadeia vertical ao lado do foco.

## Regras comuns

Barra inteligente animada: desconectado Conectar, Afinador e
Ajustes, sem presets; conectado Pedal, Presets, Biblioteca,
Afinador e Ajustes. Tablet a partir de 600dp usa trilho
lateral rolável com os mesmos itens.
Item novo da barra entra com animação suave, troca de aba
anima sem atrasar a navegação. Todo diálogo tem X visível de
48dp com rótulo Fechar nos três idiomas, fechar com animação
do sistema e voltar continua funcionando. Voltar navega dentro
do app e só fecha no fim da pilha. Desenho de borda a borda,
sem barra preta, ícones do sistema escuros no claro e claros
no escuro e no OLED. Nada cortado nos três idiomas: texto
quebra, botão cresce e a rolagem passa da barra. Alvo de toque
mínimo de 48dp, estado nunca só por cor, conectado também por
texto e ponto, bloco ligado também por nome e chave.

## Afinador em aba própria, 2.6.1

Prévia aprovada `previa/previa-tonka-afinador-aba.html` como
especificação. A barra do afinador sobre o preset saiu. A aba
Afinador existe conectado e desconectado, nas duas interfaces,
claro, escuro e OLED, celular e tablet. Título Afinador,
explicação do toque na corda, cartão Microfone do celular com
Sempre o microfone interno, cartão de permissão com borda
vermelha quando falta permissão e o medidor apagado atrás,
nota grande, frequência, cents em vermelho ou verde, medidor,
escala -50, 0 e +50, seis cordas alvo com nome grande e nome
completo embaixo, afinações em chips roláveis na ordem
cromático, violão padrão, guitarra padrão, meio tom abaixo,
um tom abaixo, Drop D, DADGAD e Open G, referência A4 com
menos e mais de 48dp e privacidade no fim. Palco limpo:
cartão em volta do medidor e semicírculo com agulha. Focada:
sem cartão e trilha horizontal com marcador. Corda automática
detectada ganha borda vermelha, corda fixa pelo toque fica
preenchida de vermelho, toque de novo volta ao automático.
Afinação e A4 guardados neste aparelho. Permissão só ao entrar
na aba, microfone interno conferido na rota, sem reserva para
Bluetooth, fone ou USB, erro visível, parar ao sair da aba,
voltar ou ir para o fundo, nada gravado nem enviado, sem som
nenhuma nota inventada. Sem liquid glass.

## Rejeitado

Primeira direção preto e vermelho genérica, amp clássico por
só mudar cor, pedalboard e rack por muita informação na tela.
Interface nova não vira reskin de outro app: o Palco limpo é
arejado e claro, a Focada é contida e escura, e as duas
convivem por escolha do usuário.

## Divergências nomeadas

O apagado do Palco limpo claro é #756E63, mais escuro que o
#9A948A da prévia, para o contraste do texto pequeno passar
de 4,5 sobre o fundo. A Focada desconectada mantém Abrir a biblioteca como texto
discreto e a memória do último preset lido com conectar e
editar cópia, porque a função não pode sumir. Os parâmetros
retráteis da Focada mostram os parâmetros reais completos do
preset, não os três por bloco da prévia, que eram ilustração.

## Rodinha, bypass e toque duplo, 2.0.3

Pedido dele no teste da 2.0.2, nas duas interfaces. Rodinha
com precisão por tipo de bloco: amp e cab uma posição por
movimento controlado, marcas de detente no arco, clique tátil
e menos e mais discretos; Mod e Reverb devagar com detente ao
trocar de tipo; contínuos suaves sem pulo; ajuste fino
afastando o dedo sem salto ao entrar. Bypass na tela
principal, conectado ou na demonstração, chave e estado
sempre visíveis, nunca dentro de parâmetros. Toque duplo num
bloco liga e desliga a modificação, Gate, Amp, Cab, Mod,
Delay e Reverb; na Focada o toque simples continua focando.

