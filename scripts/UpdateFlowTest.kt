package app.tankfree

/**
 * Prova fora do aparelho do fluxo de atualização: asset exato
 * novo e antigo, e estado do APK baixado esperando instalar.
 * Baixado e íntegro fica pronto para o botão Instalar, já
 * instalada limpa o estado, arquivo quebrado não vira botão.
 */
fun updateCheck(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("ok: $msg")
}

fun main() {
    updateCheck(
        UpdateFlow.assetNames("2.0.2") ==
            listOf("tonka-2.0.2.apk", "tankfree-2.0.2.apk"),
        "asset novo primeiro, antigo como segunda opção",
    )
    updateCheck(
        UpdateFlow.isAssetName("tonka-2.0.2.apk", "2.0.2"),
        "asset tonka aceito",
    )
    updateCheck(
        UpdateFlow.isAssetName("tankfree-2.0.2.apk", "2.0.2"),
        "asset antigo aceito",
    )
    updateCheck(
        !UpdateFlow.isAssetName("outro-2.0.2.apk", "2.0.2"),
        "asset estranho recusado",
    )
    updateCheck(
        UpdateFlow.isNewer("2.0.0", "2.0.1"),
        "2.0.1 é mais nova que 2.0.0",
    )
    updateCheck(
        !UpdateFlow.isNewer("2.0.2", "2.0.2"),
        "mesma versão não é nova",
    )
    updateCheck(
        UpdateFlow.pendingState("2.0.2", "2.0.1", true, 100L, 100L) ==
            UpdateFlow.Pending.READY,
        "baixado íntegro fica pronto para instalar",
    )
    updateCheck(
        UpdateFlow.pendingState("2.0.2", "2.0.2", true, 100L, 100L) ==
            UpdateFlow.Pending.STALE,
        "já instalada limpa o pendente",
    )
    updateCheck(
        UpdateFlow.pendingState("2.0.2", "2.0.1", false, 0L, 100L) ==
            UpdateFlow.Pending.BROKEN,
        "arquivo sumido não vira botão",
    )
    updateCheck(
        UpdateFlow.pendingState("2.0.2", "2.0.1", true, 50L, 100L) ==
            UpdateFlow.Pending.BROKEN,
        "tamanho diferente não vira botão",
    )
    updateCheck(
        UpdateFlow.pendingState(null, "2.0.1", false, 0L, 0L) ==
            UpdateFlow.Pending.NONE,
        "sem pendente, sem botão",
    )
    updateCheck(
        UpdateFlow.PROVIDER_AUTHORITY == "app.tankfree.fileprovider",
        "authority literal do provedor confere com manifesto",
    )
    println("UpdateFlowTest: tudo verde")
}
