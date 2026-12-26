# PocketMonitor 0.4.16 · Übergabe vom 26. Dezember 2026

**Der Nutzer hat den Abruf aus dem Adressbuch nach dem Update getestet und bestätigt, dass er funktioniert.** Diese Rückmeldung kam nach dem Commit und aktualisiert den offenen Bedienungstest in [PROJECT_STATUS.md](PROJECT_STATUS.md#anon-req-im-kontaktbuch-in-0416). Es gibt keinen gemeldeten Fehler und keinen weiteren Entwicklungsauftrag.

## Stand vor dieser Übergabe

26. Dezember 2026, 22:02 Uhr MEZ. Branch `main`, HEAD `dad857e601530b6a755661d7e4abb1508b03b4f7`. Push und Remote-HEAD wurden im vorherigen Schritt bestätigt. Der lokale Tracking-Branch stimmt überein. Index und Arbeitsbaum sauber, keine unversionierten Dateien. Nur diese Übergabe ändert `HANDOFF.md` und bleibt uncommitted. Für die Übergabe keine neuen Tests, Geräte- oder Remote-Zugriffe.

## ANON REQ im Kontaktbuch · Build 21

- [Kontakte → Repeater](README.md#repeater-abrufen-und-speichern) bietet ohne DISCOVER oder Login zwei bewusste Aktionen. Typ 2 holt Name und Eigentümerinfo gemeinsam, auch bei leerer Info. Typ 1 holt die Regionen separat. Die Antworten bleiben im [Kontaktdialog](app/src/main/java/de/meshcore/pocketmonitor/ui/ContactOverview.kt), der gespeicherte Name bleibt erhalten. [DISCOVER](app/src/main/java/de/meshcore/pocketmonitor/ui/DiscoverView.kt) verwendet dieselben Bedienelemente.
- [ReadContactInfo und ReadDiscoverInfo](app/src/main/java/de/meshcore/pocketmonitor/protocol/CompanionManagement.kt) unterscheiden die Zielprüfung. [CompanionConnection](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt) verlangt beim Adressbuch den passenden Companion und einen frisch per vollständigem Schlüssel bestätigten Repeater. Fehlende oder temporäre Kontakte sind nur bei DISCOVER zulässig. Gemeinsame serielle Sitzung ab Protokoll 13, BLE-MTU mindestens 151 oder TCP.
- **DIRECT Zero Hop ist Nutzervorgabe.** [DiscoverPath](app/src/main/java/de/meshcore/pocketmonitor/protocol/DiscoverPath.kt) sichert Flood- oder Mehrhop-Pfade je Companion und Ziel vor der Änderung. Erst nach bestätigten null Hops senden. Nach Antwort oder Funk-Timeout wiederherstellen und zurücklesen. Bei Abbruch kann Zero Hop bestehen bleiben. Der nächste manuelle Abruf desselben Ziels am selben Companion prüft zuerst die Wiederherstellung. Für die Funkanfrage erneut tippen.

## Prüfstand vom 26. Dezember 2026

- Host · [Debug vor Versionswechsel](app/build/reports/tests/testDebugUnitTest/index.html) und [R8-Release 0.4.16](app/build/reports/tests/testReleaseUnitTest/index.html) gebaut, je 219 JVM-Tests bestanden, keine übersprungen. [Debug-Lint](app/build/reports/lint-results-debug.html) und [Release-Lint](app/build/reports/lint-results-release.html) je 0 Fehler, 7 Warnungen, 1 Hinweis. Lokale Berichte können überschrieben werden.
- Simulation · [JVM-Pfadtests](app/src/test/java/de/meshcore/pocketmonitor/DiscoverPathTest.kt) mit synthetischen Kontaktframes einschließlich Schlüsselprüfung, Zero Hop und Wiederherstellung. Keine BLE-Simulation, SQLite-Instrumentierung oder Emulatorprüfung für diesen Stand.
- Moto G77 · Nach Zertifikatsvergleich mit lokalem Debugschlüssel von 0.4.15 aktualisiert. [Installierte Release-APK](app/build/outputs/apk/release/pocketmonitor-0.4.16-release.apk) bytegleich zurückgelesen, SHA-256 `af2b003243d106a5c33d0d52498dedd37f22caa6fa03884fd05e69aea7f0e947`. MainActivity kalt in 787 ms gestartet. [Installationsbeleg](PROJECT_STATUS.md#anon-req-im-kontaktbuch-in-0416)
- Reale HF · Erfolgreicher Praxistest laut Nutzer. Keine eigene Funkmessung durch Codex. Companion, Firmware, Transport, einzelne Abfragetypen und Pfadbytes wurden im Feedback nicht aufgeschlüsselt.

## Empfehlungen für die nächste Sitzung

1. Den Adressbuchabruf als praktisch bestätigt behandeln. Bei späteren Pfadänderungen mit gesondertem Funkauftrag prüfen, ob der zuvor gelesene Pfad nach Erfolg und Timeout wieder übereinstimmt und die Wiederherstellung nach Trennung ohne erneute Aussendung erfolgt.
2. Die HF-Diagnose aus 0.4.15 bleibt ein eigenes Thema. Der Nutzer übernimmt den Praxistest mit M1 und T1000-E. Bei Rückmeldung Anzeige und gekürzte Antworten je Firmware und Transport mit den lokalen Ausgaben vergleichen. Die bisherigen Beispiele sind Parser-Fixtures.
3. Ältere offene Punkte bei passendem Auftrag aufgreifen, darunter dauerhaftes DISCOVER-Speichern nach Neustart, CLI-Tastatur, TalkBack, Sortierung nach Neustart und Temperaturanzeige. Bei Historienänderungen den [Standardrunner](AGENTS.md#datenbanktests) isoliert bis PASS ausführen.

## HF-Diagnose · Build 20

[Bedienung](README.md#hf-diagnose) · [Projektstand](PROJECT_STATUS.md#hf-diagnose-in-0415) · [Version](app/build.gradle.kts) · [Projektregeln](AGENTS.md)

- Unter **Verbindung** erscheint die Diagnose nach der ersten gültigen Antwort. [HfSession und Parser](app/src/main/java/de/meshcore/pocketmonitor/protocol/HfDiagnostics.kt) prüfen ab Companion-Protokoll 14 je Sitzung einzeln `get lbt.stats`, `get cad.stats` und `get cad.ceiling`. So funktionieren auch Forks mit Teilunterstützung unabhängig vom Namen. Nach erfolgloser Ersterkennung ist die nächste Verbindung der nächste Prüfzeitpunkt.
- [CompanionConnection](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt) verwendet die [lokale CLI](app/src/main/java/de/meshcore/pocketmonitor/protocol/CompanionManagement.kt) mit gespiegeltem Präfix. Nachrichtenabruf und Queue-Commits haben Vorrang. Ein laufender Befehl darf nach Schließen auslaufen. Bei unklarem Timeout sperrt die Sitzung zum Schutz vor verspäteten Antworten auch den Nachrichtenabruf bis zur Neuverbindung. Keine Repeater-CLI, Funkversuche, Parameteränderungen oder Zähler-Resets für die Diagnose.
- [HF-Ansicht](app/src/main/java/de/meshcore/pocketmonitor/ui/HfDialog.kt) aktualisiert beim Öffnen, manuell und optional alle 60 Sekunden im Vordergrund. Die Uhrzeit gilt für den letzten erfolgreichen Teilabruf. Einzelwerte werden bei Fehler oder nach zwei Minuten als veraltet markiert. Busy entspricht `busy / (clr + busy)` und misst keine zeitliche Kanalauslastung. Fehlalarme je Probe entsprechen `f / p`. Bei Nenner null steht ein Strich.
- MeshCore `26079dea` spiegelt das Präfix auch bei unbekannten Befehlen. ZephCore `de9471b` belegt CAD und Sampler r/b/a/d. Für LBT und Ceiling liegen die Nutzerbeispiele vor. Die Bedeutung von c/l bleibt offen. Lange Antworten können ohne Fortsetzung abgeschnitten werden. Fehlende Felder nicht als Null interpretieren.
- Nur Live-Werte im Sitzungsspeicher. SQLite-Historie, Zeitreihen, Gerätevergleiche und Frozen-Backoff-Auswertung sind zurückgestellt.

## Frühere Rückmeldungen des Nutzers

- Vor Build 19 bestätigte der Nutzer bei mehreren Repeatern Name, Eigentümerinfo und Regionen. Er meldete die Neustartsperre beim Speichern und die Ablehnung bekannter Kontakte mit abweichendem Pfad. Die tatsächlich verwendeten Pfadbytes und Firmwareversionen sind unbekannt.
- Der Nutzer bestätigte den vContact in 0.4.9 im Praxistest.

- Für 0.4.7 hat der Nutzer Repeater-CLI, Routing und Nachbarliste praktisch getestet und freigegeben. Schon für 0.4.4 meldete er zuverlässige Statusabfragen bei allen Repeatern, zu denen er Zugang hat. Einzelne Firmwarestände, Routen, Wiederholungen und Fehlerfälle wurden dabei nicht protokolliert. [Projektstand](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand)
- Am 13. Dezember bestätigte der Nutzer PocketMonitor als seine Haupt-App für MeshCore. Der tägliche Funkbetrieb, TCP mit einem echten MeshCore-Wi-Fi-Companion sowie Kanalverwaltung, Empfangspfad-Dialog, Kartenbedienung und Sync-Indikator haben sich im Alltag bewährt. Die Rückmeldung enthält keine Einzelprotokolle zu Endpunkt-Eingabe, Hintergrundempfang, Reconnect, bewusstem Trennen oder zur Privat-Sortierung nach Prozessneustart. [Alltagserfahrung](PROJECT_STATUS.md#rückmeldung-aus-dem-alltag)

## Leitlinien und verbleibende Risiken

- BLE und TCP teilen sich die serielle Sitzung. Transportabschluss, Firmware-Annahme und Funkantwort getrennt behandeln. Bei Repeater- und Room-Login sowie Status fehlen eindeutige Anfrage-Tags. Späte Antworten desselben Ziels können mehrdeutig sein. Pfade vor Anfragen rücklesen und CLI-Befehle nach Timeout nur auf erneute Bedienaktion senden. [Entwicklungsregeln](AGENTS.md)
- Der [Nachrichtenabruf](docs/message-sync.md) wartet auf Writer-Identifikation und alle offenen Commits. Ein Prozessabbruch nach Entnahme aus der Firmware-Queue kann Nachrichten verlieren. Ohne Anfrage-ID bleiben verspätete Antworten während eines neuen Abrufs mehrdeutig. Beim Restore die gesamte Writer-Kette und unbestätigte Scope-Markierungen beider Datenbestände erhalten.
- Ungelesene Unterhaltungen zuerst, getrennte Sortiermodi, Favoriten über vollständige Schlüssel desselben Companions. Scrollanker, numerische dB-Werte neben Balken und alle gemeldeten Temperaturen in Empfangsreihenfolge erhalten. [Telemetrie](app/src/main/java/de/meshcore/pocketmonitor/protocol/TelemetryQuery.kt)

Vor APK-Wechsel Ziel und Signatur prüfen. Erste Aussendungen brauchen eine bewusste Bedienaktion. Zugangsdaten, private Schlüssel und echte Chatdaten bleiben aus Git, Doku und Prüfbelegen. [Projektregeln](AGENTS.md)
