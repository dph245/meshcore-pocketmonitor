# PocketMonitor · Übergabe vom 13. Dezember 2026

## Git-Stand vor der Übergabe

Branch `main`, HEAD `3d499d4cb5eabe9f6a22bf799ec01b9e5a5aa3ea` (0.4.6, Build 11). Der Index und der Arbeitsbaum waren sauber. Es gab keine unversionierten Dateien. Der lokale Verweis `origin/main` zeigt auf denselben Commit. Der Push und das Remote-HEAD wurden im Release-Lauf bestätigt. Die Übergabe aktualisiert ausschließlich die bereits versionierte `HANDOFF.md` im Arbeitsbaum.

## Erreicht

- [0.4.6 (Build 11)](app/build.gradle.kts) wurde auf dem Moto G77 über 0.4.5 installiert, kalt gestartet, committet und gepusht. Der beauftragte Release ist abgeschlossen. Die Regeln für weitere Arbeiten stehen in [AGENTS.md](AGENTS.md).
- „Nachrichten → Repeater-Administration“ liegt direkt neben „Roomserver“. Die durchsuchbare Liste zeigt Repeater-Favoriten zuerst. Die Detailansicht bietet Anmeldung, Status und manuell abrufbare Seiten der Nachbarliste. [Navigation](app/src/main/java/de/meshcore/pocketmonitor/ui/MonitorScreen.kt) · [Repeater-Ansicht](app/src/main/java/de/meshcore/pocketmonitor/ui/RepeaterAdminView.kt)
- In „Privat“ und „Roomserver“ kommen ungelesene Unterhaltungen zuerst. Innerhalb des jeweiligen Lesestatus stehen Favoriten oben, dann gilt „A–Z“ oder „Letzter Eingang“. Die Zuordnung nutzt die vollständigen Kontaktschlüssel aus der geladenen Kontaktliste des gewählten Companions. [Sortierung](app/src/main/java/de/meshcore/pocketmonitor/ui/ChannelView.kt)
- Die vorige Übergabe zu DISCOVER bleibt fachlich gültig. RX und TX zeigen jeweils den numerischen dB-Wert neben den Balken. Im Kanalchat stammt der Scope aus dem ersten noch gespeicherten verknüpften Funkframe. [DISCOVER-Anzeige](app/src/main/java/de/meshcore/pocketmonitor/ui/DiscoverView.kt) · [Kanalchat und Scope](README.md#öffentlicher-kanaltext-und-scopes)

## Entscheidungen für die Weiterarbeit

- Repeater- und Roomserver-Anmeldung verwenden mit MeshCore `26079dea` den gemeinsamen ausstehenden Firmware-Anfrageplatz. Transportabschluss, `SENT` und Funkantwort sind getrennt. Login- und Status-Pushes enthalten ein Sechs-Byte-Präfix ohne Anfrage-Tag. Die frühere Neuverbindungssperre bei ausbleibender Funkantwort wurde durch einen manuellen Neuversuch nach Ablauf des Antwortfensters ersetzt. Bei unklarem seriellem Befehlszustand bleibt die Neuverbindung erforderlich. Eine alte Antwort desselben Ziels, die erst im neuen Antwortfenster eintrifft, bleibt mehrdeutig. [Sitzungslogik](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt) · [Bedienung](README.md#repeater-fernverwaltung)
- Die Nachbarliste verwendet `CMD_SEND_BINARY_REQ` mit Request-Typ `0x06`, Version 0. Die App ordnet `0x8C` dem Tag aus `SENT` zu. Jede Seite ist ein eigener Abruf. Änderungen am Repeater können Einträge zwischen Seiten verschieben. Namen werden nur bei eindeutiger Zuordnung des Acht-Byte-Präfixes angezeigt. [Wire-Format](app/src/main/java/de/meshcore/pocketmonitor/protocol/RepeaterNeighbours.kt)
- Optional gespeicherte Server-Passwörter werden erst nach bestätigter Anmeldung geschrieben. Der gerätegebundene Speicher verwendet AES-GCM mit Android Keystore und bindet jeden Eintrag an den vollständigen Companion- und Zielschlüssel sowie den Zieltyp. Er liegt außerhalb der Sicherungen. Gespeicherte Einträge lassen sich im Anmeldedialog löschen. Der Nachrichtenabgleich lässt ein offenes Passwortfeld editierbar und pausiert lediglich die Sendeaktion. [Passwortspeicher](app/src/main/java/de/meshcore/pocketmonitor/security/ServerPasswords.kt) · [Eingabe](app/src/main/java/de/meshcore/pocketmonitor/ui/ServerPasswordEditor.kt)

## Prüfstand

Die Belege stammen aus dem Release-Lauf am 13. Dezember 2026. Für diese Übergabe wurden vorhandene Dateien geprüft.

| Ebene | Befund |
|---|---|
| Host | R8-Release erfolgreich. 161 JVM-Tests bestanden, 0 Fehler, Fehlschläge oder übersprungene Tests. Neue Abdeckung umfasst Nachbarseiten, Tag-Zuordnung, Passwortdatensätze und Favoritenpriorität in beiden Sortiermodi. [JVM-Berichte](app/build/test-results/testReleaseUnitTest/) · [Lint](app/build/reports/lint-results-release.txt) mit 0 Fehlern, 5 bestehenden Warnungen und 1 bestehendem Hinweis. |
| Simulation | Für 0.4.6 wurde keine separate BLE-Simulation durchgeführt. Die JVM-Tests verwenden synthetische Frames. |
| Emulator und SQLite | Für 0.4.6 ist kein Emulatorlauf belegt. SQLite-Instrumentierung wurde im Release-Lauf nicht ausgeführt. Der historische Abbruch in `verifyPrivateContactFilter` ist für den aktuellen Stand ungeklärt. [Historische Prüfungen](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand) |
| Hardware | Der Release-Lauf bestätigt Zertifikatsabgleich, Installation über 0.4.5, gemeldete Version 0.4.6 (11) und erfolgreichen Kaltstart. Die vorhandene temporäre ADB-Rücklesedatei wurde bei der Übergabe erneut bytegleich mit der lokalen APK verglichen. Die Bedienung des neuen Tabs und der Sortierung war kein Teil dieses Laufs. [Projektstand](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand) |
| Reale HF | Der Nutzer meldete für 0.4.4 zuverlässige Statusabfragen bei allen Repeatern, zu denen er Zugang hat. Firmware, Routen und Fehlerfälle wurden dabei nicht einzeln protokolliert. Zu 0.4.5 meldete er, dass der Teststand funktioniert. Für 0.4.6 wurde kein eigener LoRa-Test durchgeführt. Der Funkabruf der Nachbarliste steht auf diesem Stand zur Prüfung aus. |

[Signierte Testgeräte-APK](app/build/outputs/apk/release/pocketmonitor-0.4.6-release-signed.apk) mit lokal bestätigter Paketversion 0.4.6 (11) und SHA-256 `4816576fd334c79bcd1473039ddc2c55ab7073dbaabe765e484bd851713a8076`. APK und Berichte sind lokale Build-Ausgaben und können bei späteren Builds ersetzt werden.

## Empfohlene nächste Schritte

1. **Bedienung auf dem Moto G77 prüfen.** Repeater-Tab neben „Roomserver“ öffnen, Favoriten in Repeater-Liste, Privat und Roomserver vergleichen und beide Chat-Sortiermodi durchgehen. Die Repeater-Liste soll nach Zurück ihren Scrollanker behalten. Eingabefokus und Tastatur sollen bei einem Nachrichtenabruf stabil bleiben.
2. **Nachbarliste und Passwortspeicherung mit einem freigegebenen Funkversuch prüfen.** Einen bekannten Repeater verwenden. Leeren Bestand und Seitenwechsel bei ausreichend vielen Einträgen prüfen. Uhrzeit des Abrufs, Präfix, Alter und SNR mit den gemeldeten Daten abgleichen. Für einen Testzugang Speichern nach bestätigter Anmeldung, verdecktes Vorausfüllen und Löschen prüfen. Firmwarestand, Transport und Route protokollieren. Reale Aussendungen und Wiederholungen bewusst auslösen.
3. **Danach den nächsten Umfang festlegen.** Die Repeater-Fern-CLI ist als Erweiterung vorgemerkt. Die DISCOVER-Sichtprüfung bei großer Schrift und der Cooldown-Test mit echter Firmware bleiben offen. [Weitere offene Prüfungen](PROJECT_STATUS.md#offene-aufgaben-und-bekannte-grenzen)

Für neue Implementierung, Installation, Git-Schreibaktionen oder Funkversuche ist in dieser Übergabe kein Folgeauftrag dokumentiert.
