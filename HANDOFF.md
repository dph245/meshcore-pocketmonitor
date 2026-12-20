# PocketMonitor 0.4.15 · Übergabe vom 21. Dezember 2026

**Der Nutzer übernimmt den Praxistest der HF-Diagnose mit ThinkNode M1 und Seeed T1000-E selbst.** Die beiden bisherigen Geräteausgaben sind Parser-Fixtures. Für Build 20 liegt noch keine Rückmeldung zur Anzeige auf dem Moto G77 vor.

## Stand vor dieser Übergabe

Am 21. Dezember um 00:43 Uhr MEZ stand `main` auf `f60f066d6896c587ace8ff6adaec65c9f0ffcd66`. Der Push auf `origin/main` wurde im Release-Durchlauf bestätigt. Der lokale Tracking-Branch stimmt überein. Index und Arbeitsbaum waren sauber, keine unversionierten Dateien. Diese Übergabe ändert ausschließlich [HANDOFF.md](HANDOFF.md) und bleibt uncommitted. Keine neuen Tests, Gerätezugriffe oder Remote-Abfragen für die Übergabe.

## HF-Diagnose · Build 20

[Bedienung](README.md#hf-diagnose) · [Projektstand](PROJECT_STATUS.md#hf-diagnose-in-0415) · [Version](app/build.gradle.kts) · [Projektregeln](AGENTS.md)

- Unter **Verbindung** erscheint die Diagnose nach der ersten gültigen Antwort. [HfSession und Parser](app/src/main/java/de/meshcore/pocketmonitor/protocol/HfDiagnostics.kt) prüfen ab Companion-Protokoll 14 je Sitzung einzeln `get lbt.stats`, `get cad.stats` und `get cad.ceiling`. So funktionieren auch Forks mit Teilunterstützung unabhängig vom Namen. Nach erfolgloser Ersterkennung ist die nächste Verbindung der nächste Prüfzeitpunkt.
- [CompanionConnection](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt) verwendet die [lokale CLI](app/src/main/java/de/meshcore/pocketmonitor/protocol/CompanionManagement.kt) mit gespiegeltem Präfix. Nachrichtenabruf und Queue-Commits haben Vorrang. Ein laufender Befehl darf nach Schließen auslaufen. Bei unklarem Timeout sperrt die Sitzung zum Schutz vor verspäteten Antworten auch den Nachrichtenabruf bis zur Neuverbindung. Keine Repeater-CLI, Funkversuche, Parameteränderungen oder Zähler-Resets für die Diagnose.
- [HF-Ansicht](app/src/main/java/de/meshcore/pocketmonitor/ui/HfDialog.kt) aktualisiert beim Öffnen, manuell und optional alle 60 Sekunden im Vordergrund. Die Uhrzeit gilt für den letzten erfolgreichen Teilabruf. Einzelwerte werden bei Fehler oder nach zwei Minuten als veraltet markiert. Busy entspricht `busy / (clr + busy)` und misst keine zeitliche Kanalauslastung. Fehlalarme je Probe entsprechen `f / p`. Bei Nenner null steht ein Strich.
- MeshCore `26079dea` spiegelt das Präfix auch bei unbekannten Befehlen. ZephCore `de9471b` belegt CAD und Sampler r/b/a/d. Für LBT und Ceiling liegen die Nutzerbeispiele vor. Die Bedeutung von c/l bleibt offen. Lange Antworten können ohne Fortsetzung abgeschnitten werden. Fehlende Felder nicht als Null interpretieren.
- Nur Live-Werte im Sitzungsspeicher. SQLite-Historie, Zeitreihen, Gerätevergleiche und Frozen-Backoff-Auswertung sind zurückgestellt.

## Prüfstand vom 21. Dezember 2026

| Ebene | Ergebnis und Beleg |
| --- | --- |
| Host | [Debug vor Versionserhöhung](app/build/reports/tests/testDebugUnitTest/index.html) und [R8-Release 0.4.15](app/build/reports/tests/testReleaseUnitTest/index.html) gebaut, je 217 JVM-Tests bestanden, keine übersprungen. [Debug-Lint](app/build/reports/lint-results-debug.html) und [Release-Lint](app/build/reports/lint-results-release.html) je 0 Fehler, 7 Warnungen, 1 Hinweis. Lokale Berichte können überschrieben werden. |
| Simulation | [Sieben HF-Tests](app/src/test/java/de/meshcore/pocketmonitor/HfDiagnosticsTest.kt) auf der JVM bestanden, darunter Geräteformate, Teilunterstützung, unbekannte Befehle, Sitzungswechsel, Antwortausfall und verspätete Antworten. Kein realer Timer-, BLE-Simulator- oder TCP-Gerätetest für die Diagnose. |
| SQLite und Emulator | Keine SQLite-Instrumentierung oder Emulatorprüfung für Build 20. |
| Moto G77 | Nach Zertifikatsvergleich Update von 0.4.14 mit lokalem Debugschlüssel, installierte [Release-APK](app/build/outputs/apk/release/pocketmonitor-0.4.15-release.apk) bytegleich zurückgelesen. SHA-256 `0d05477d1e874cd4733eb3d6e360b099f932b576880647d2d1b29b3002cdd41f`. MainActivity kalt in 613 ms gestartet. [Installationsbeleg](PROJECT_STATUS.md#hf-diagnose-in-0415) |
| Reale HF | Keine Aussendung oder HF-Messung durch Codex für Build 20. Praxistest beider Companions durch den Nutzer offen. |

## Empfohlene nächste Schritte

1. Nutzerergebnisse für M1 und T1000-E auswerten. Je Gerät Firmwarestand und Transport berücksichtigen. Anzeige, aktuellen Arbeitspunkt, Prozentwerte und eventuell gekürzte Zeilen gegen die jeweilige lokale Ausgabe prüfen. Die Zähler können zwischen Abrufen steigen.
2. Bei entsprechender Rückmeldung prüfen, ob der 60-Sekunden-Abruf beim Schließen und im Hintergrund endet und der Nachrichtenempfang weiterläuft. Auf originaler Firmware ohne passende Antworten muss die Ansicht verborgen bleiben. BLE und TCP getrennt bewerten. Keine eigenen Funkversuche ohne Auftrag.
3. Frühere offene Themen nur bei passendem Auftrag fortsetzen. [DISCOVER 0.4.14](PROJECT_STATUS.md#discover-in-0414) wartet auf Nachweise zu Pfadwiederherstellung nach Erfolg, Timeout und Abbruch sowie dauerhaftem Speichern nach Neustart. Name und Eigentümerinfo gemeinsam abrufen, Regionen separat. Bekannte Schlüssel nicht erneut speichern, temporäre Plätze nie löschen. Weitere Punkte sind CLI-Tastatur, TalkBack, Sortierung nach Neustart und Temperaturanzeige. Bei Historienänderungen den [Standardrunner](AGENTS.md#datenbanktests) isoliert bis PASS ausführen.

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
