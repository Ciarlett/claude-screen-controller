# Contribuire

Segnalazioni, idee e modifiche sono benvenute. Per un cambiamento grande apri prima una issue, così ne parliamo.

## Dove sta cosa

Tutto è in `app/src/main/java/it/vale/screencontroller/`.

| File | Cosa contiene |
|---|---|
| `McpServer.kt` | server HTTP, MCP e accessi (OAuth con PKCE) |
| `Tunnel.kt`, `Hub.kt` | tunnel, accensione, notifiche |
| `ControlService.kt` | lettura e controllo dello schermo, esecuzione dei passi |
| `DeviceTools.kt` | funzioni del telefono: SMS, file, posizione e altre |
| `Guard.kt` | app bloccate e codici nascosti |
| `Glow.kt` | bagliore lungo i bordi |
| `Screens.kt`, `MainActivity.kt` | interfaccia |

Gli strumenti che Claude vede sono descritti in `app/src/main/assets/tools.json`.

## Prove

```bash
gradle :app:testDebugUnitTest
```

Per provare anche il server con il client MCP ufficiale, dalla cartella del progetto e in due terminali:

```bash
npm install --no-save @modelcontextprotocol/sdk && node test-e2e/e2e.mjs /tmp/porta
E2E=/tmp/porta gradle :app:testDebugUnitTest
```

Se ripeti la prova, usa un nome nuovo al posto di `/tmp/porta`.

Tocchi, gesti e screenshot vanno provati su un telefono vero.

## Regole che non si toccano

- Claude non deve poter approvare i propri accessi, riaccendere l'app o usare la schermata di Claude Screen Controller.
- **Spegni** deve fermare subito qualsiasi azione.
- Una nuova funzione che invia, spende o cancella chiede conferma sul telefono.

## APK firmato

Crea `firma.properties` nella cartella principale, con `file=`, `password=` e `alias=`, poi esegui `gradle :app:assembleRelease`. Il file e il keystore sono esclusi da Git: non pubblicarli.

## Licenza dei contributi

Il progetto usa la licenza [AGPL-3.0](LICENSE) (`AGPL-3.0-only`). Inviando una modifica accetti di distribuirla con la stessa licenza, e resti titolare del tuo copyright. All'inizio dei file nuovi aggiungi:

```
SPDX-FileCopyrightText: 2026 Il tuo nome
SPDX-License-Identifier: AGPL-3.0-only
```

Se riusi codice di altri, mantieni il loro copyright e controlla che la licenza sia compatibile con l'AGPL-3.0.
