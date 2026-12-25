<p align="center"><img src="docs/copertina.svg" alt="Claude Screen Controller: Claude cerca la strada di casa sulle mappe del telefono, un passo dopo l'altro" width="100%"></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-11%2B-FF6B35?style=for-the-badge&labelColor=0B0908" alt="Android 11 o più recente">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licenza-AGPL--3.0-FF6B35?style=for-the-badge&labelColor=0B0908" alt="Licenza AGPL-3.0"></a>
  <img src="https://img.shields.io/badge/strumenti-29-FF6B35?style=for-the-badge&labelColor=0B0908" alt="29 strumenti">
</p>

<p align="center">
  <a href="https://ciarlett.github.io/claude-screen-controller/"><b>Sito</b></a> ·
  <a href="https://github.com/Ciarlett/claude-screen-controller/releases"><b>Scarica l'app</b></a> ·
  <a href="#come-si-usa">Come si usa</a> ·
  <a href="#protezioni">Protezioni</a> ·
  <a href="README.en.md">English</a>
</p>

Chiedi a Claude "apri le mappe e cerca la strada per casa" e lui lo fa: legge lo schermo, tocca, scrive e apre le app al posto tuo. Il server MCP gira dentro il telefono, e funziona solo quando lo accendi tu.

> [!NOTE]
> Progetto personale e indipendente. Non è un'app di Anthropic, che non l'ha approvata né sponsorizzata. "Claude" è un marchio di Anthropic.

**Sito e download: [ciarlett.github.io/claude-screen-controller](https://ciarlett.github.io/claude-screen-controller/)**

![Schermata principale, approvazione con numero ed elenco dei permessi](docs/schermate.svg)

## Prima di installarla

> [!WARNING]
> Questa app dà a un'intelligenza artificiale un controllo ampio sul telefono. È sperimentale ed è stata provata su un solo telefono.

- Claude può sbagliare: guarda cosa fa e premi **Ferma** se qualcosa non va.
- Ciò che legge sullo schermo arriva a Claude e passa dal tunnel di Cloudflare o di ngrok.
- Messaggi e pagine web possono contenere testi scritti per ingannare un'IA. Chiudi ciò che non vuoi far leggere.

## Come si usa

1. Scarica l'APK dalle [release](https://github.com/Ciarlett/claude-screen-controller/releases) e installalo. Serve un telefono a 64 bit (arm64). Play Protect può mostrare un avviso, perché l'app chiede permessi molto forti.
2. Premi **Accendi** e completa le voci in "Da completare".
3. Premi **Copia indirizzo** e aggiungilo su claude.ai come connettore personalizzato.
4. Nell'app approva solo se vedi lo stesso numero mostrato dalla pagina di Claude.

<details>
<summary>"Controllo dello schermo" è grigio</summary>

Impostazioni → App → Claude Screen Controller → ⋮ → **Consenti impostazioni con limitazioni**. Poi torna nell'app e riprova.
</details>

<details>
<summary>L'indirizzo cambia</summary>

Quello temporaneo cambia se l'app si chiude o il telefono si riavvia. In **Indirizzo** scegli **Fisso** e incolla la chiave di un account ngrok gratuito: resta sempre uguale.
</details>

## Cosa può fare

| | |
|---|---|
| **Schermo** | leggere, screenshot, toccare, scorrere, scrivere, tasti di sistema |
| **App** | elencarle, aprirle, aprire link |
| **Telefono** | notifiche, volume, luminosità, torcia, Non disturbare, appunti, posizione |
| **Dati** | contatti, calendario, SMS, chiamate, file |

- **Più passi in una richiesta.** Con `run_steps` Claude può aprire un'app, trovare una chat, controllare il nome e scrivere, tutto in una volta.
- **Tocca per nome.** Se due elementi hanno lo stesso testo si ferma, invece di indovinare.
- **Si vede sempre.** Mentre Claude lavora, un bagliore scorre lungo i bordi dello schermo.

## Protezioni

- Ogni accesso va approvato a mano nell'app, e si può revocare.
- **Spegni** è sempre nelle notifiche e ferma subito ogni azione.
- Le app di banche, pagamenti e password riconosciute dal nome sono bloccate. L'elenco non è completo: controllalo.
- I campi password sono nascosti. I codici usa e getta vengono coperti nel testo letto, **non negli screenshot**.
- SMS, chiamate e file da sovrascrivere chiedono conferma sul telefono. I messaggi inviati toccando lo schermo di altre app, come WhatsApp, **no**.

Hai trovato un problema di sicurezza? Leggi [SECURITY.md](SECURITY.md).

## Come funziona

![Claude passa dal tunnel, il telefono chiede la tua approvazione e poi esegue](docs/flusso.svg)

Il server gira dentro l'app: non c'è nessun altro computer da installare. Prima di ogni azione l'app controlla di essere accesa e che l'app sullo schermo non sia bloccata.

## Compilare

Servono Android SDK 35 con NDK, JDK 17, Go e Gradle 8.14.

```bash
git clone https://github.com/Ciarlett/claude-screen-controller
cd claude-screen-controller
ANDROID_NDK_HOME=/percorso/ndk bash scripts/prepara.sh   # compila i tunnel e scarica il carattere
gradle :app:assembleDebug
```

Come è organizzato il codice e come si fanno le prove: [CONTRIBUTING.md](CONTRIBUTING.md).

## Licenza

Copyright © 2026 Ciarlett.

Claude Screen Controller è software libero, distribuito con la [GNU Affero General Public License v3.0](LICENSE) (`AGPL-3.0-only`), senza alcuna garanzia. Puoi usarlo, studiarlo, modificarlo e ridistribuirlo, anche a pagamento. Se distribuisci una versione, modificata o no, devi fornire anche il codice sorgente con la stessa licenza. Se la modifichi e altri la usano attraverso una rete, devi offrire il sorgente anche a loro.

La versione 2.1 e il codice pubblicato prima del 25 dicembre 2026 restano disponibili anche con la licenza MIT con cui erano usciti.

L'app include programmi di altri, ognuno con la sua licenza e il suo copyright:

| Componente | Licenza |
|---|---|
| [cloudflared](https://github.com/cloudflare/cloudflared), con [una piccola modifica](scripts/cloudflared.patch) per riconnettersi più in fretta | Apache 2.0 |
| [ngrok-go](https://github.com/ngrok/ngrok-go) | MIT |
| AndroidX, Jetpack Compose, Kotlin | Apache 2.0 |
| Icone [Lucide](https://lucide.dev), in parte da Feather | ISC, MIT |
| Carattere [Source Serif 4](https://github.com/adobe-fonts/source-serif) | OFL 1.1 |

I testi completi, comprese le librerie usate dai due tunnel, sono in [`licenze.txt`](app/src/main/assets/licenze.txt), [`licenze-terzi-1.txt`](app/src/main/assets/licenze-terzi-1.txt) e [`licenze-terzi-2.txt`](app/src/main/assets/licenze-terzi-2.txt). Ogni file indica la propria licenza con un identificatore [SPDX](https://spdx.dev), oppure in [`REUSE.toml`](REUSE.toml).
