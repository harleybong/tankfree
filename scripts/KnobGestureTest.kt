package app.tankfree

fun knobCheck(cond: Boolean, msg: String) {
    if (!cond) throw AssertionError(msg)
    println("ok: $msg")
}

fun main() {
    // Amp discreto: passo de 30, fino de 58, histerese de 12.
    // Tremida de poucos pixels não sai da posição.
    val amp = KnobGesture(4, 8, 30f, 58f, 64f, 12f, 100f, 500f)
    var y = 500f
    repeat(60) { i ->
        y = 500f + if (i % 2 == 0) 4f else -4f
        knobCheck(amp.onMove(100f, y) == 4, "tremida não muda o amp")
    }
    // Arrasto controlado de um passo sobe exatamente um amp.
    knobCheck(amp.onMove(100f, 469f) == 5, "um passo sobe um amp")
    knobCheck(amp.lastSteps == 1, "detente de um passo")
    // Tremida na borda não alterna entre 4 e 5: descer pede o
    // passo inteiro mais a histerese.
    repeat(40) { i ->
        val yy = 470f + if (i % 2 == 0) 6f else -6f
        knobCheck(amp.onMove(100f, yy) == 5, "borda sem alternar")
    }
    knobCheck(amp.onMove(100f, 505f) == 5, "histerese segura a inversão")
    knobCheck(amp.onMove(100f, 515f) == 4, "inversão completa desce um")
    // Arrasto longo atravessa posições, sem passar do teto, e
    // descer do teto responde sem folga acumulada.
    val ampTop = KnobGesture(7, 8, 30f, 58f, 64f, 12f, 0f, 500f)
    knobCheck(ampTop.onMove(0f, 100f) == 8, "amp para no teto 9")
    knobCheck(ampTop.onMove(0f, 145f) == 7, "desce do teto sem folga")
    // Ajuste fino afastando para o lado: passo maior, sem salto
    // ao entrar no fino no meio do arrasto.
    val fine = KnobGesture(4, 8, 30f, 58f, 64f, 12f, 100f, 500f)
    knobCheck(fine.onMove(100f, 475f) == 4, "antes do passo nada muda")
    knobCheck(fine.onMove(220f, 475f) == 4, "entrar no fino não salta")
    knobCheck(fine.onMove(220f, 445f) == 4, "fino pede arrasto maior")
    knobCheck(fine.onMove(220f, 440f) == 5, "fino sobe um passo só")
    // Cab 0 a 8 igual, piso respeitado.
    val cab = KnobGesture(0, 8, 30f, 58f, 64f, 12f, 0f, 500f)
    knobCheck(cab.onMove(0f, 600f) == 0, "cab para no piso 0")
    knobCheck(cab.onMove(0f, 565f) == 1, "cab sobe um do piso sem folga")

    // Contínuo 0 a 127: suave, um a um no arrasto lento, sem
    // pulo ao trocar para o fino.
    val cont = KnobGesture(50, 127, 2.5f, 9f, 64f, 1f, 100f, 500f)
    var last = 50
    var yy = 500f
    repeat(40) {
        yy -= 2.5f
        val v = cont.onMove(100f, yy)
        knobCheck(v - last in 0..1, "contínuo sobe de um em um")
        last = v
    }
    knobCheck(last == 90, "contínuo acompanhou o arrasto")
    val beforeFine = cont.onMove(240f, yy)
    knobCheck(beforeFine == 90, "fino no contínuo não salta")
    knobCheck(cont.onMove(240f, yy - 9f) == 91, "fino contínuo um a um")
    knobCheck(
        KnobGesture(127, 127, 2.5f, 9f, 64f, 1f, 0f, 0f)
            .onMove(0f, -5000f) == 127,
        "contínuo para no teto",
    )
    knobCheck(
        KnobGesture(15, 127, 2.5f, 9f, 64f, 1f, 0f, 500f)
            .onMove(Float.NaN, Float.NaN) == 15,
        "coordenada inválida não muda nem quebra",
    )

    // Tipo em zonas: passo de 6 por posição, trocar de tipo
    // pede arrasto controlado, sem saltar de chorus a tremolo.
    val typed = KnobGesture(20, 127, 6f, 16f, 64f, 3f, 0f, 500f)
    knobCheck(typed.onMove(0f, 497f) == 20, "tremida não muda o tipo")
    knobCheck(typed.onMove(0f, 380f) == 40, "tipo anda posição a posição")

    // Menos e mais: um passo por toque, limitado nas pontas.
    knobCheck(KnobGesture.stepped(8, 1, 8) == 8, "mais no teto fica")
    knobCheck(KnobGesture.stepped(0, -1, 8) == 0, "menos no piso fica")
    knobCheck(KnobGesture.stepped(4, 1, 8) == 5, "mais sobe um")

    // Toque duplo: simples não dispara, segundo rápido no mesmo
    // bloco dispara, outro bloco ou demora não.
    val tap = DoubleTapTracker()
    knobCheck(!tap.tap(5, 1000L), "toque simples não alterna")
    knobCheck(tap.tap(5, 1200L), "toque duplo alterna")
    knobCheck(!tap.tap(5, 1300L), "terceiro toque recomeça")
    knobCheck(!tap.tap(11, 1400L), "outro bloco não fecha o duplo")
    knobCheck(tap.tap(11, 1600L), "duplo no outro bloco alterna")
    knobCheck(!tap.tap(5, 2000L), "simples depois do duplo")
    knobCheck(!tap.tap(5, 2600L), "demorou, não é duplo")
    tap.tap(5, 3000L)
    tap.reset()
    knobCheck(!tap.tap(5, 3100L), "arrasto no meio cancela o duplo")

    println("KnobGestureTest verde")
}
