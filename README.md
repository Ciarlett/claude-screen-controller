# Claude Screen Controller

App Android che permette a Claude di usare il tuo telefono: legge lo schermo, tocca, scrive, apre le app. Si collega come connettore MCP e funziona solo quando la accendi tu.

**L'app e il codice arrivano a breve in questa pagina.** Android 11 o più recente, telefoni a 64 bit (arm64)

> Progetto personale e indipendente. Non è un'app di Anthropic, che non l'ha approvata né sponsorizzata. "Claude" è un marchio di Anthropic.

## Cosa può fare

| | |
|---|---|
| Schermo | leggere, screenshot, toccare, scorrere, scrivere, tasti di sistema |
| App | elencarle, aprirle, aprire link |
| Telefono | notifiche, volume, luminosità, torcia, Non disturbare, appunti, posizione |
| Dati | contatti, calendario, SMS, chiamate, file |

## Protezioni

- Ogni accesso va approvato a mano nell'app, e si può revocare.
- **Spegni** è sempre nelle notifiche e ferma subito ogni azione.
- Le app di banche, pagamenti e password riconosciute dal nome sono bloccate. L'elenco non è completo: controllalo.
- I campi password sono nascosti. I codici usa e getta vengono coperti nel testo letto, **non negli screenshot**.
- SMS, chiamate e file da sovrascrivere chiedono conferma sul telefono. I messaggi inviati toccando lo schermo di altre app, come WhatsApp, no.

## Da sapere

- Claude può sbagliare: guarda cosa fa e premi **Ferma** se qualcosa non va.
- Ciò che Claude legge sullo schermo arriva a Claude e passa dal tunnel di Cloudflare o di ngrok.
- È una versione sperimentale, provata su un solo telefono.
