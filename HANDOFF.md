# PocketMonitor · Übergabe vom 15. Dezember 2026

## Stand vor dieser Übergabe

Am 15. Dezember 2026 stand `main` auf `384026831140b1e32e7076ddc3f16b631d742a6a`, laut lokalem Git-Status gleichauf mit `origin/main`. Der Index enthielt keine Änderungen. Im Arbeitsbaum waren AGENTS.md, PROJECT_STATUS.md, README.md, app/build.gradle.kts, CompanionConnection.kt, CompanionManagement.kt, DiscoverSearches.kt, DiscoverView.kt, MonitorScreen.kt und DiscoverSearchesTest.kt geändert. Neu und unversioniert waren DiscoverInfo.kt, DiscoverPath.kt und die zugehörigen beiden Testdateien. Der Übergabeschritt selbst aktualisiert ausschließlich [HANDOFF.md](HANDOFF.md). Der Nutzer hat anschließend Commit und Push beauftragt.

## DISCOVER in 0.4.14 (Build 19)

[Bedienung](README.md#repeater-abrufen-und-speichern) · [Projektstand](PROJECT_STATUS.md#discover-in-0414) · [Version](app/build.gradle.kts) · [Entwicklungsregeln](AGENTS.md)

- [DiscoverView.kt](app/src/main/java/de/meshcore/pocketmonitor/ui/DiscoverView.kt) öffnet Details per Tipp. Der Nutzer möchte eine gemeinsame Abfrage für Name und Eigentümerinfo, um Airtime zu sparen. Regionen bleiben separat. Die Antworten sind im [Suchlauf](app/src/main/java/de/meshcore/pocketmonitor/protocol/DiscoverSearches.kt) an Companion und vollständigen Schlüssel gebunden.
- [DiscoverInfo.kt](app/src/main/java/de/meshcore/pocketmonitor/protocol/DiscoverInfo.kt) ordnet binäre Antworten dem SENT-Tag zu. Ein Name mit abschließendem Zeilenumbruch und leerer Eigentümerinfo ist gültig. Ohne Trennzeichen bleibt die Antwort ungültig. Eine alte Firmware als Ursache früherer Ausfälle ist unbestätigt.
- MeshCore `26079dea` verwendet den Kontaktpfad für den Hinweg. Der leere Rückweg in ANON REQ allein reicht daher nicht. [DiscoverPath.kt](app/src/main/java/de/meshcore/pocketmonitor/protocol/DiscoverPath.kt) erkennt Zero Hop auch bei 0x40 und 0x80. [CompanionConnection.kt](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt) sichert den Pfad je Companion und Ziel vor der Umstellung, liest ihn vor dem Senden zurück und stellt ihn nach Antwort oder Funk-Timeout mit frischen Kontaktfeldern wieder her. Ein zwischenzeitlich geänderter Mehrhop- oder Flood-Pfad bleibt erhalten.
- Bei Trennung oder unklarem seriellem Zustand kann Zero Hop zurückbleiben. Nach Neuverbindung löst erst der nächste manuelle Abruf desselben Ziels die Prüfung der offenen Sicherung aus. Er sendet keine neue ANON REQ. Für die Funkanfrage erneut tippen.
- Speichern nur auf Tastendruck. Bei vorhandenem Schlüssel bleibt der Button deaktiviert. Ohne Namen schlägt die App acht Hex-Zeichen vor. Ab Build 19 ist ein manueller Schreibversuch auf einen temporären Typ-0-Platz möglich. Ein solcher Platz kann belegt bleiben und im regulären Kontaktabruf fehlen. Nie zum Freigeben löschen, da die Firmware die nachfolgenden Einträge verschiebt. Firmware-OK allein genügt nicht. Einzelabfrage und vollständige Liste müssen Schlüssel, Typ, Name und Zero Hop bestätigen.

## Prüfstand vom 15. Dezember 2026

Vorhandene Belege gelesen, keine Tests für die Übergabe neu gestartet. Lokale Build-Ausgaben können ersetzt werden.

| Ebene | Stand und Ergebnis |
| --- | --- |
| Host | R8-Release erfolgreich. [Debug](app/build/reports/tests/testDebugUnitTest/index.html) und [Release](app/build/reports/tests/testReleaseUnitTest/index.html) je 210 JVM-Tests bestanden, keine übersprungen. [Debug-Lint](app/build/reports/lint-results-debug.html) und [Release-Lint](app/build/reports/lint-results-release.html) je 0 Fehler, 7 Warnungen, 1 Hinweis. |
| Protokollsimulation | Synthetische Frames und Zustandsübergänge auf der JVM bestanden. [Antworten](app/src/test/java/de/meshcore/pocketmonitor/DiscoverInfoTest.kt), [Pfade und Speicherprüfung](app/src/test/java/de/meshcore/pocketmonitor/DiscoverPathTest.kt), [Suchläufe](app/src/test/java/de/meshcore/pocketmonitor/DiscoverSearchesTest.kt). Kein BLE-Simulator oder TCP-Gerätetest für Build 19. |
| SQLite und Emulator | Keine SQLite-Instrumentierung für Build 19. Kein Emulatorlauf belegt. Frühere Ergebnisse gelten für die in [PROJECT_STATUS.md](PROJECT_STATUS.md) genannten Stände. |
| Moto G77 | Nach Zertifikatsvergleich über 0.4.13 installiert, APK bytegleich zurückgelesen, MainActivity kalt in 512 ms gestartet. Die [Release-APK](app/build/outputs/apk/release/pocketmonitor-0.4.14-release.apk) wurde lokal mit dem Android-Debugschlüssel signiert. SHA-256 `17fc91a2d0725079a35f936905608abacf7d8cf54572aae750f35d09d96efc03`. Keine Abnahme des Detaildialogs auf dem Gerät. |
| Reale HF | Der Nutzer übernimmt den Funk-Test. Kein Funkversuch durch Codex für Build 19. Pfadwiederherstellung und Speicherung am realen Companion sind offen. |

## Priorität für die nächste Sitzung

1. Nutzerergebnisse für Build 19 auswerten. Bei bekannten Repeatern ursprünglichen Pfad einschließlich Hash-Breite vor und nach Erfolg und Funk-Timeout vergleichen. Nach Abbruch prüfen, ob der nächste manuelle Abruf nur den Pfad wiederherstellt. Keine eigenen Funkversuche ohne Auftrag.
2. Bei unbekannten Repeatern nach ANON REQ die getrennten Ergebnisse von Schlüsselabfrage und Kontaktliste aufnehmen. Auch bei zwei Treffern ist die Beständigkeit nach einem späteren Neustart noch offen. Bei Abweichungen Firmwarestand und konkrete Meldung erfragen. Keine automatische Wiederholung.
3. Frühere offene Themen bei passendem Auftrag weiterführen. CLI-Tastatur ohne Wortvorschläge, TalkBack im Chat, Sortierung nach Prozessneustart und Temperaturanzeige auf M1 und T1000-E bleiben zu prüfen. Bei Historienänderungen den [Standardrunner](AGENTS.md#datenbanktests) isoliert bis PASS ausführen. [Weitere offene Prüfungen](PROJECT_STATUS.md#offene-aufgaben-und-bekannte-grenzen)

## Rückmeldung des Nutzers

- Vor Build 19 bestätigte der Nutzer bei mehreren Repeatern Name, Eigentümerinfo und Regionen. Er meldete die Neustartsperre beim Speichern und die Ablehnung bekannter Kontakte mit abweichendem Pfad. Die tatsächlich verwendeten Pfadbytes und Firmwareversionen sind unbekannt.
- Der Nutzer bestätigte den vContact in 0.4.9 im Praxistest.

- Für 0.4.7 hat der Nutzer Repeater-CLI, Routing und Nachbarliste praktisch getestet und freigegeben. Schon für 0.4.4 meldete er zuverlässige Statusabfragen bei allen Repeatern, zu denen er Zugang hat. Einzelne Firmwarestände, Routen, Wiederholungen und Fehlerfälle wurden dabei nicht protokolliert. [Projektstand](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand)
- Am 13. Dezember bestätigte der Nutzer PocketMonitor als seine Haupt-App für MeshCore. Der tägliche Funkbetrieb, TCP mit einem echten MeshCore-Wi-Fi-Companion sowie Kanalverwaltung, Empfangspfad-Dialog, Kartenbedienung und Sync-Indikator haben sich im Alltag bewährt. Die Rückmeldung enthält keine Einzelprotokolle zu Endpunkt-Eingabe, Hintergrundempfang, Reconnect, bewusstem Trennen oder zur Privat-Sortierung nach Prozessneustart. [Alltagserfahrung](PROJECT_STATUS.md#rückmeldung-aus-dem-alltag)

## Leitlinien und verbleibende Risiken

- BLE und TCP teilen sich die serielle Sitzung. Transportabschluss, Firmware-Annahme und Funkantwort getrennt behandeln. Bei Repeater- und Room-Login sowie Status fehlen eindeutige Anfrage-Tags. Späte Antworten desselben Ziels können mehrdeutig sein. Pfade vor Anfragen rücklesen und CLI-Befehle nach Timeout nur auf erneute Bedienaktion senden. [Entwicklungsregeln](AGENTS.md)
- Der [Nachrichtenabruf](docs/message-sync.md) wartet auf Writer-Identifikation und alle offenen Commits. Ein Prozessabbruch nach Entnahme aus der Firmware-Queue kann Nachrichten verlieren. Ohne Anfrage-ID bleiben verspätete Antworten während eines neuen Abrufs mehrdeutig. Beim Restore die gesamte Writer-Kette und unbestätigte Scope-Markierungen beider Datenbestände erhalten.
- Ungelesene Unterhaltungen zuerst, getrennte Sortiermodi, Favoriten über vollständige Schlüssel desselben Companions. Scrollanker, numerische dB-Werte neben Balken und alle gemeldeten Temperaturen in Empfangsreihenfolge erhalten. [Telemetrie](app/src/main/java/de/meshcore/pocketmonitor/protocol/TelemetryQuery.kt)

Vor APK-Wechsel Ziel und Signatur prüfen. Erste Aussendungen brauchen eine bewusste Bedienaktion. Zugangsdaten, private Schlüssel und echte Chatdaten bleiben aus Git, Doku und Prüfbelegen. [Projektregeln](AGENTS.md)
