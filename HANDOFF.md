# PocketMonitor · Übergabe vom 14. Dezember 2026

## Stand vor dieser Übergabe

Am 14. Dezember 2026 um 19:25 MEZ standen `main` und der lokale Verweis `origin/main` auf `e267d6db0f48da646f5dd31013f753dcd9aca682`. Der Push war in der Release-Sitzung bestätigt worden. Index und Arbeitsbaum waren sauber, ohne unversionierte Dateien. Diese Übergabe ändert ausschließlich die versionierte `HANDOFF.md` lokal und ungestagt.

## Ergebnis und Review

PocketMonitor verbindet MeshCore-Nachrichten und Funkdiagnose mit einer offline lesbaren SQLite-Historie. [0.4.8 (Build 13)](app/build.gradle.kts) ist auf dem Moto G77 installiert. Die Nachprüfung schloss alle acht [Auditbefunde](PROJECT_STATUS.md#auditkorrekturen-in-048) samt Randfällen auf Quellcode- und JVM-Ebene. Kein weiterer bestätigter Regressionsfehler im Prüfumfang. Die Empfehlung für den Produktivbetrieb bleibt bis zur praktischen Integrationsprüfung bedingt.

- [Nachrichtenabruf](docs/message-sync.md) erst nach Writer-Identifikation und allen offenen Commits fortsetzen, auch nach Reconnect. Der Companion entnimmt die Nachricht bereits beim Abruf. Ein Prozessabbruch vor dem Commit kann sie weiterhin verlieren. Ein frühes WAITING löst nach Antwort-Timeout keinen sofortigen Neuversuch aus. Erst ein verarbeiteter verspäteter Eintrag oder eine gültige Einbyte-Leerantwort gibt den Folgeabruf frei. Eine weitere Leerantwort nach Beginn des nächsten Abrufs bleibt ohne Anfrage-ID mehrdeutig. [Regressionstests](app/src/test/java/de/meshcore/pocketmonitor/MessageSyncQueueTest.kt)
- Der Restore wartet auf die gesamte Writer-Kette, auch über Sitzungen ohne SELF_INFO. Eine ältere Sicherung kann den aktuellen Gerätezustand nicht bestätigen. Daher bleiben unbestätigte Scope-Markierungen aus beiden Datenbeständen erhalten. Ab Protokoll 8 löscht die Initialisierung die Markierung erst nach Schreibabschluss und exaktem OK für den Reset. [Restore](app/src/main/java/de/meshcore/pocketmonitor/rx/HistoryBackup.kt) · [Sitzungstests](app/src/test/java/de/meshcore/pocketmonitor/SessionRegressionTest.kt)
- DEVICE_INFO wird nach Version und Transportbudget geprüft. Manuelles TRACE wertet die monotone Deadline auch vor dem Timer-Callback aus. Der Anteil beantworteter gespeicherter Versuche ist keine Funkzustellquote. DISCOVER begrenzt die Anzeige auf 20 Läufe mit je 256 Antworten und zählt weitere Treffer ohne Kürzung des Journals. [Messreihen](docs/trace-series.md) · [DISCOVER](README.md)

- Kanäle, Privat und Roomserver haben getrennte Sortiereinstellungen. Ungelesene Unterhaltungen erscheinen zuerst. In Privat und Roomserver stehen innerhalb des jeweiligen Lesestatus die Favoriten oben. Deren Zuordnung nutzt vollständige Kontaktschlüssel desselben Companions. Repeater-Favoriten stehen in der Repeater-Liste zuerst, deren Scrollanker beim Öffnen eines Repeaters erhalten bleibt. [Projektstand](PROJECT_STATUS.md#implementiert)
- DISCOVER zeigt für RX und TX die numerischen dB-Werte neben den Balken. Im Kanalchat stammt der Scope aus dem ersten noch gespeicherten verknüpften Funkframe. [DISCOVER-Anzeige](app/src/main/java/de/meshcore/pocketmonitor/ui/DiscoverView.kt) · [Kanalchat und Scope](README.md#öffentlicher-kanaltext-und-scopes)

## Rückmeldung des Nutzers

- Für 0.4.7 hat der Nutzer Repeater-CLI, Routing und Nachbarliste praktisch getestet und freigegeben. Schon für 0.4.4 meldete er zuverlässige Statusabfragen bei allen Repeatern, zu denen er Zugang hat. Einzelne Firmwarestände, Routen, Wiederholungen und Fehlerfälle wurden dabei nicht protokolliert. [Projektstand](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand)
- Am 13. Dezember bestätigte der Nutzer PocketMonitor als seine Haupt-App für MeshCore. Der tägliche Funkbetrieb, TCP mit einem echten MeshCore-Wi-Fi-Companion sowie Kanalverwaltung, Empfangspfad-Dialog, Kartenbedienung und Sync-Indikator haben sich im Alltag bewährt. Die Rückmeldung enthält keine Einzelprotokolle zu Endpunkt-Eingabe, Hintergrundempfang, Reconnect, bewusstem Trennen oder zur Privat-Sortierung nach Prozessneustart. [Alltagserfahrung](PROJECT_STATUS.md#rückmeldung-aus-dem-alltag)

## Entscheidungen für die Weiterarbeit

- BLE und TCP teilen sich eine serielle Companion-Sitzung. Sie trennt Transportabschluss, Firmware-Annahme und Funkantwort, weil viele Antworten keine Anfrage-ID enthalten. Die Wiederverbindung hält sich an die Companion-Identität. Journal und Historie bewahren Funkbytes und einzelne Empfangspfade. Chatnachrichten werden auf Nachrichtenebene dedupliziert. [Entwicklungsregeln](AGENTS.md#companion-transport-funk-und-datensicherheit)
- Mit MeshCore `26079dea` teilen Repeater-Login, Repeater-Status und Roomserver-Login einen ausstehenden Firmware-Anfrageplatz. Login- und Status-Pushes tragen ein Sechs-Byte-Präfix ohne Anfrage-Tag. Die frühere Neuverbindungssperre bei ausbleibender Funkantwort wurde durch einen manuellen Neuversuch nach Ablauf des Antwortfensters ersetzt. Bei unklarem seriellem Befehlszustand bleibt die Neuverbindung nötig. Ein später Push desselben Ziels kann in einem neuen Antwortfenster mehrdeutig bleiben. Manuelle Pfade und Flood-Reset werden vor der Anfrage im selben seriellen Vorgang rückgelesen. [Sitzungslogik](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt)
- Jede angeforderte Nachbarseite nutzt `CMD_SEND_BINARY_REQ` (Typ `0x06`, Version 0) mit Tag-Zuordnung aus `SENT`. Änderungen am Repeater können Einträge zwischen Seiten verschieben. Namen werden nur bei eindeutiger Zuordnung des Acht-Byte-Präfixes angezeigt. [Wire-Format](app/src/main/java/de/meshcore/pocketmonitor/protocol/RepeaterNeighbours.kt)
- CLI-Antworten werden anhand des eindeutigen Kontaktpräfixes und des gespiegelten Befehlspräfixes zugeordnet. CLI-Klartext bleibt außerhalb des Journals. Timeout und Wiederverbindung lösen keine erneute CLI-Aussendung aus. Optional gespeicherte Server-Passwörter sind an Companion, Ziel und Zieltyp gebunden und liegen im privaten Speicher außerhalb der Sicherungen. Der Nachrichtenabgleich lässt ein offenes Passwortfeld editierbar und pausiert die Sendeaktion. [CLI-Format](app/src/main/java/de/meshcore/pocketmonitor/protocol/RepeaterCli.kt) · [Passwortspeicher](app/src/main/java/de/meshcore/pocketmonitor/security/ServerPasswords.kt) · [Passworteingabe](app/src/main/java/de/meshcore/pocketmonitor/ui/ServerPasswordEditor.kt)

## Prüfstand vom 14. Dezember 2026

Für die Übergabe wurden vorhandene Belege gelesen. Es wurden keine Prüfungen gestartet.

| Ebene | Befund |
| --- | --- |
| Host | Vor der Versionsanhebung bestanden je 190 JVM-Tests in Debug und Release. Lint je 0 Fehler, 5 Warnungen, 1 Hinweis. Nach Versionsanhebung R8-Release erfolgreich, [Release-JVM](app/build/test-results/testReleaseUnitTest/) 190 bestanden, keine übersprungen, [Lint](app/build/reports/lint-results-release.txt) unverändert. |
| Simulation | Für 0.4.8 keine BLE-Simulation durchgeführt. Die JVM-Zustandstests prüfen keine vollständige Android-Handler-Abfolge. [Frühere Simulationen](docs/trace-series.md#prüfungen) |
| Emulator und SQLite | Emulatorlauf für 0.4.8 unbekannt. [Instrumentierung](app/src/androidTest/java/de/meshcore/pocketmonitor/HistoryInstrumentation.kt) kompiliert, nicht ausgeführt. Historischer Abbruch in `verifyPrivateContactFilter` auch auf Vergleichsbasis 0.2.1, aktueller Status offen. |
| Hardware | Moto G77 nach Zertifikatsvergleich von 0.4.7 auf 0.4.8 aktualisiert. APK bytegleich zurückgelesen, MainActivity kalt in 591 ms gestartet. [Gerätestand](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand) |
| Reale HF | Keine Funkversuche für 0.4.8. Frühere Nutzerangaben und die separate [AX.25-Abnahme](docs/packet-radio-rf-acceptance.md) gelten für ältere Stände. Connected Mode über VIA blieb ohne Funknachweis. |

Die lokal mit dem Android-Debugschlüssel signierte [Release-APK](app/build/outputs/apk/release/pocketmonitor-0.4.8-release.apk) hat SHA-256 `2ada97a3ccb068fa24d89cc64dd41ce11928e4c042a2014b5164782cd391449b`. Build-Ausgaben sind lokal und können ersetzt werden.

## Offene Punkte und empfohlene nächste Schritte

1. **Bei beauftragter Geräteprüfung zuerst SQLite und Restore prüfen.** Vor APK-Wechsel Ziel und Signatur prüfen. [Instrumentierungsrunner](AGENTS.md#datenbanktests) muss PASS melden. Scope-Markierungen müssen auch für im Backup fehlende Geräte nach erneuter Registrierung erhalten bleiben.
2. **Ohne HF mit simuliertem Companion prüfen.** Langsame Commits, Reconnect, frühes WAITING und verspätete Nachrichten oder Leerantworten kombinieren. Kein Abruf vor dem letzten Commit, genau ein Folgeabruf bei freigegebenem Hinweis. Unter Dauerlast Speicher, WAL und Writer-Rückstau beobachten.
3. **Bei beauftragter Android-Prüfung die Privat-Sortierung gezielt nachstellen.** Auf dem Moto G77 unterschiedliche Sortiermodi für Privat, Kanäle und Roomserver wählen und den Prozess neu starten. Alle drei Einstellungen sollen erhalten bleiben. Eingabefokus beim Nachrichtenabruf, Sammel-Lesen und die Speicherung von Repeater-Passwörtern bleiben gesonderte Bedienprüfungen. Bei Arbeiten an der Historie den Instrumentierungsrunner erneut ausführen und einen etwaigen Fehler in `verifyPrivateContactFilter` mit dem Vergleichsstand abgleichen.
4. **Bei beauftragter Funkabnahme die gewünschten Einzelfälle mit dokumentierter Firmware, Route und Funkparametern prüfen.** Für Repeater sind Retry-/Fallback-Grenzfälle, Seitenwechsel, leere Nachbarlisten und Rollen offen. Für die MeshCore-Funkpfade tatsächlichen Empfang, passende ACKs und Zuordnung der Antworten am vorgesehenen Ziel belegen. Roomserver-Rollen und Backup-/Identitätsumzug mit passenden Testgeräten sind weitere eigenständige Praxisprüfungen. [Offene Aufgaben](PROJECT_STATUS.md#offene-aufgaben-und-bekannte-grenzen)

Installation, Git-Schreibaktionen und Funkversuche richten sich nach dem jeweils beauftragten Umfang. Erste Aussendungen brauchen eine bewusste Bedienaktion. Zugangsdaten, private Schlüssel und echte Chatdaten bleiben aus Git, Doku und Prüfbelegen. [Projektregeln](AGENTS.md)
