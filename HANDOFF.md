# PocketMonitor · Übergabe vom 15. Dezember 2026

## Stand vor dieser Übergabe

Am 15. Dezember 2026 standen `main` und `origin/main` auf `23594c4bfcacef6779541a36b802a9c0701af8fd`. Der Index war leer, es gab keine unversionierten Dateien. Im Arbeitsbaum waren [CompanionTerminal.kt](app/src/main/java/de/meshcore/pocketmonitor/ui/CompanionTerminal.kt), [app/build.gradle.kts](app/build.gradle.kts), [README.md](README.md) und [PROJECT_STATUS.md](PROJECT_STATUS.md) für 0.4.11 geändert. Die Übergabe selbst ändert ausschließlich [HANDOFF.md](HANDOFF.md). Commit und Push sind anschließend beauftragt.

## Ergebnis

[0.4.11 (Build 16)](app/build.gradle.kts) ist auf dem Moto G77 installiert. Die lokal mit dem Android-Debugschlüssel signierte [Release-APK](app/build/outputs/apk/release/pocketmonitor-0.4.11-release.apk) hat SHA-256 `dbc62231c795e99a0e701719882f9358fdccdded50e8edb57733c3dad7a8279d`. Build-Ausgaben sind lokal und können ersetzt werden.

- Auf Nutzerwunsch sollen beide CLIs Befehle unverändert lassen. Die vorhandene Compose-Einstellung allein fordert keine explizite Unterdrückung der Wortvorschläge an. Daher entfernt `CliKeyboard` am gemeinsamen Befehlsfeld das Android-Flag für Autokorrektur und setzt `TYPE_TEXT_FLAG_NO_SUGGESTIONS`. Die Tastatur kann die Vorgabe ignorieren. Normale Chats bleiben unverändert. [CLI-Eingabe](PROJECT_STATUS.md#cli-eingabe-in-0411)
- `6a4674d` und `9fd3d4e` ergänzen [Kanalnavigation](app/src/main/java/de/meshcore/pocketmonitor/ui/ChannelView.kt) und [Seitenzählung](app/src/main/java/de/meshcore/pocketmonitor/rx/CompanionHistory.kt). Der Cursor hält ältere Seiten bei neuen Eingängen stabil. Die Gesamtzahl folgt dem Navigationspfad. Die letzte Zählung wird wiederverwendet, weil die globale Revision auch bei fremden Funkframes steigt. Gemessene Textbreiten bestimmen, wann die Seitenangabe kompakt wird und Pfeile genügen.
- `b52c6b0` behebt den dreizeiligen Platzhalter bei 240 dp und 150 % Schrift. Der [Kanalchat](app/src/main/java/de/meshcore/pocketmonitor/ui/GroupComposer.kt) legt bei Bedarf Bytezähler und Senden unter das Feld. [Privat und Roomserver](app/src/main/java/de/meshcore/pocketmonitor/ui/PrivateComposer.kt) reservieren über [StableStatus](app/src/main/java/de/meshcore/pocketmonitor/ui/StableStatus.kt) Platz für den Beschäftigt-Status. Längere Scope- und Routingtexte dürfen umbrechen.
- Seit `16b88f4` erfolgt bei ZInkCore und ZephCore der Zeitabgleich vor der Kontaktliste. Die heuristische vContact-Erkennung beeinflusst Anzeige und lokale ID-Sortierung, die Zeitstempel bleiben erhalten. [Projektstand](PROJECT_STATUS.md)
- `8263d10` korrigiert die historische Room-Assertion. Zwei Queue-Einträge ergeben einen Beitrag mit zwei Synchronisationen und null Funkempfängen. Beide TCP-Fixtures beantworten die lokale Temperaturabfrage `27 00 00 00`. Die frühere Blockade der Folgeprüfungen ist behoben.

## Prüfstand vom 15. Dezember 2026

Für die Übergabe wurden vorhandene Belege gelesen und keine Tests neu gestartet.

| Ebene | Stand und Ergebnis |
| --- | --- |
| Host | R8-Release 0.4.11 erfolgreich. [Release-JVM](app/build/reports/tests/testReleaseUnitTest/index.html) 196 bestanden, keine übersprungen. [Release-Lint](app/build/reports/lint-results-release.html) 0 Fehler, 6 Warnungen, 1 Hinweis. Der Debug-Stand mit CLI-Änderung vor der Versionserhöhung bestand ebenfalls 196 JVM-Tests. |
| Android-SQLite und Simulation | Vollständiger [Standardrunner](app/src/androidTest/java/de/meshcore/pocketmonitor/HistoryInstrumentation.kt) mit Paging auf dem Moto G77 unter separater Debug-ID bestanden, einschließlich Backup-Restore, TCP-Loopback und TRACE. Dieser Lauf lag vor den adaptiven UI-Anpassungen. Für Build 16 wurden SQLite-Instrumentierung und BLE-Simulation nicht erneut ausgeführt. |
| Geräte-UI | CLI-Tastaturverhalten für Build 16 offen. Vor 0.4.10 separate synthetische Debug-Ansichten auf dem Moto G77. Navigation bei normaler Schrift und 320/240 dp mit 150 % Schrift bestanden. Auf Seite 1 bei 50.001 Nachrichten im Median 3,99 ms mit Cache und 14,52 ms mit Neuzählung. Scrollmessungen stammen vom Vorgängerstand `6a4674d`. Alle 99 Eingabeprüfungen bestanden, Fokus und Positionen bei Statuswechsel stabil. [Messwerte und Grenzen](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand) |
| Hardware | Release-Update auf 0.4.11 über 0.4.10 nach Zertifikatsvergleich. Zurückgelesene APK bytegleich, Kaltstart der MainActivity in 490 ms. Die beiden temporären UI-Test-Apps wurden entfernt. |
| Emulator | Für diesen Stand kein Lauf belegt. |
| Reale HF | Keine Funkversuche für diesen Release. Frühere Nutzerangaben und die [AX.25-Abnahme](docs/packet-radio-rf-acceptance.md) betreffen ältere Stände. Connected Mode über VIA bleibt ohne Funknachweis. |

## Rückmeldung des Nutzers

- Der Nutzer bestätigte den vContact in 0.4.9 im Praxistest.

- Für 0.4.7 hat der Nutzer Repeater-CLI, Routing und Nachbarliste praktisch getestet und freigegeben. Schon für 0.4.4 meldete er zuverlässige Statusabfragen bei allen Repeatern, zu denen er Zugang hat. Einzelne Firmwarestände, Routen, Wiederholungen und Fehlerfälle wurden dabei nicht protokolliert. [Projektstand](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand)
- Am 13. Dezember bestätigte der Nutzer PocketMonitor als seine Haupt-App für MeshCore. Der tägliche Funkbetrieb, TCP mit einem echten MeshCore-Wi-Fi-Companion sowie Kanalverwaltung, Empfangspfad-Dialog, Kartenbedienung und Sync-Indikator haben sich im Alltag bewährt. Die Rückmeldung enthält keine Einzelprotokolle zu Endpunkt-Eingabe, Hintergrundempfang, Reconnect, bewusstem Trennen oder zur Privat-Sortierung nach Prozessneustart. [Alltagserfahrung](PROJECT_STATUS.md#rückmeldung-aus-dem-alltag)

## Leitlinien und verbleibende Risiken

- BLE und TCP teilen sich die serielle Sitzung. Transportabschluss, Firmware-Annahme und Funkantwort getrennt behandeln. Bei Repeater- und Room-Login sowie Status fehlen eindeutige Anfrage-Tags. Späte Antworten desselben Ziels können mehrdeutig sein. Pfade vor Anfragen rücklesen und CLI-Befehle nach Timeout nur auf erneute Bedienaktion senden. [Entwicklungsregeln](AGENTS.md)
- Der [Nachrichtenabruf](docs/message-sync.md) wartet auf Writer-Identifikation und alle offenen Commits. Ein Prozessabbruch nach Entnahme aus der Firmware-Queue kann Nachrichten verlieren. Ohne Anfrage-ID bleiben verspätete Antworten während eines neuen Abrufs mehrdeutig. Beim Restore die gesamte Writer-Kette und unbestätigte Scope-Markierungen beider Datenbestände erhalten.
- Ungelesene Unterhaltungen zuerst, getrennte Sortiermodi, Favoriten über vollständige Schlüssel desselben Companions. Scrollanker, numerische dB-Werte neben Balken und alle gemeldeten Temperaturen in Empfangsreihenfolge erhalten. [Telemetrie](app/src/main/java/de/meshcore/pocketmonitor/protocol/TelemetryQuery.kt)

## Empfohlene nächste Schritte bei entsprechendem Auftrag

1. In Companion- und Repeater-CLI mit der eingesetzten Tastatur einen synthetischen Befehl ohne Absenden eingeben. Prüfen, ob Leerzeichen keine Ersetzungen auslösen und Wortvorschläge ausbleiben. Für die Repeater-CLI ist ein bestätigter Admin-Zugang nötig. Funkanmeldung nur bei entsprechendem Auftrag.
2. Im vollständigen Chat mit Tastatur und TalkBack prüfen, dass Feld, Navigation und Sendeaktion erreichbar bleiben. Nach Prozessneustart alle drei Sortiermodi kontrollieren. Bei M1 und T1000-E Firmware und Temperaturanzeige mit den tatsächlichen Antworten abgleichen. Diese Punkte bleiben offen.
3. Bei weiteren Historienänderungen den [Standardrunner](AGENTS.md#datenbanktests) isoliert bis PASS ausführen. Für Dauerlast langsame Commits über Sitzungswechsel, frühes MSG_WAITING und verspätete Antworten kombinieren. Vor dem letzten Commit darf kein Abruf erfolgen, danach bei vorgemerktem Hinweis genau einer. WAL und Writer-Rückstau beobachten.
4. Reale Funkabnahme und Identitätsumzug nur im beauftragten Umfang durchführen. Firmware, Route, Empfang und passende ACKs getrennt belegen. [Offene Praxisprüfungen](PROJECT_STATUS.md#offene-aufgaben-und-bekannte-grenzen)

Vor APK-Wechsel Ziel und Signatur prüfen. Erste Aussendungen brauchen eine bewusste Bedienaktion. Zugangsdaten, private Schlüssel und echte Chatdaten bleiben aus Git, Doku und Prüfbelegen. [Projektregeln](AGENTS.md)
