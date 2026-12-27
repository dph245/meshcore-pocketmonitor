# PocketMonitor 0.4.18 · Übergabe vom 27. Dezember 2026

Vor der Übergabe stand `main` auf `21ee5b4352a5646aeec53d344819f0317388c4ed`. Push auf `origin/main` separat per Remote-Hash bestätigt. Index und Arbeitsbaum sauber, keine unversionierten Dateien. Die Übergabe folgt auf Nutzerwunsch als eigener Commit nur für HANDOFF.md.

## GPS und Skyplot · Build 23

[Projektstand](PROJECT_STATUS.md) und [Regeln](AGENTS.md). Der sechste Tab liest die lokale CLI ab Protokoll 14. [GpsDiagnostics](app/src/main/java/de/meshcore/pocketmonitor/protocol/GpsDiagnostics.kt) erkennt Antworten einzeln, da ältere Firmware bei unbekannten Unterbefehlen allgemeinen GPS-Status liefern kann. Keine Firmware-Namensliste, keine Konfigurationsänderung. Manuelles Aktualisieren prüft erneut, Live wiederholt erkannte Abfragen im Vordergrund. [GpsTab](app/src/main/java/de/meshcore/pocketmonitor/ui/GpsTab.kt) hält Daten nur für die Sitzung im Tab.

[CompanionConnection](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt) fragt den Kopf zuletzt ab, damit für die Seiten 30 Sekunden bleiben. Die Nachrichtenwarteschlange hat zwischen Befehlen Vorrang. [GpsSky](app/src/main/java/de/meshcore/pocketmonitor/protocol/GpsSky.kt) akzeptiert nur vollständige Aufnahmen mit derselben ID, maximal 64 Satelliten. Leerer Kopf ist gültig. [GpsSkyPanel](app/src/main/java/de/meshcore/pocketmonitor/ui/GpsSkyPanel.kt) zeigt Norden oben und den Zenit mittig. 255 bedeutet fehlender Signalwert, 0 ist gültig. Die getrennte Fixmessung erlaubt keine Zuordnung zu einzelnen Satelliten. Referenz ist ZInkCore `247a413b`, Testprofil sky7.

## Belege vom 27. Dezember

- Host · [Debug](app/build/reports/tests/testDebugUnitTest/index.html) und [Release](app/build/reports/tests/testReleaseUnitTest/index.html) je 229/229 bestanden. [Release-Lint](app/build/reports/lint-results-release.html) ohne Fehler, sieben Warnungen und ein Hinweis. R8-Build erfolgreich.
- Simulation · [JVM-Fixtures](app/src/test/java/de/meshcore/pocketmonitor/GpsSkyTest.kt) mit sieben echten sky7-Seiten, Grenzen und Fehlerfällen bestanden. Kein separater BLE-Simulator-, Emulator- oder SQLite-Instrumentierungslauf für den Skyplot.
- Hardware · [Lokale Release-APK](app/build/outputs/apk/release/pocketmonitor-0.4.18-release.apk) mit bisherigem Testschlüssel über 0.4.17 auf Moto G77 installiert. Zertifikat und APK-Hash abgeglichen, Kaltstart 358 ms. Nutzerbilder belegen vier Systeme vor dem Fix (25 gemeldet, 10 Signalwerte) und im Standby (29 gemeldet, 15 Signalwerte, 9 im Fix). Transport und automatische Aktualisierung sind aus den Bildern nicht ableitbar. Bilder enthalten Standortdaten und bleiben außerhalb des Projekts.
- Reale HF · GNSS-Empfang am T1000-E belegt. Keine neue LoRa-Messung für diese Änderung.

## Nächste Schritte · Empfehlungen

1. Ausgeklappte Liste, Auswahl bei eng benachbarten Punkten, große Schrift und Querformat prüfen. Auswahl muss Diagramm und Zeile derselben Systemkennung und PRN zuordnen. Überlappende Punkte sind auf den Nutzerbildern sichtbar. Beschriftungen werden bei Platzmangel ausgelassen.
2. Live über BLE und TCP mit Nachrichtenabruf prüfen. Keine gemischten Seiten, kein Blockieren der Queue. Bei Standby nach Ablauf neue leere Aufnahme erwarten. Aufnahmezeit von aktueller Uhrzeit unterscheiden.
3. Ältere Firmware ohne Format 1 prüfen. GPS-Grunddiagnose muss ohne Skyplot bedienbar bleiben. Keine weiteren Installationen oder Funkaussendungen beauftragt.

## Weiterhin gültige Nutzerhinweise

PocketMonitor ist die Haupt-App des Nutzers. Der Adressbuchabruf in 0.4.16 ist laut Nutzer praktisch bestätigt. Name und Eigentümerinfo gemeinsam per ANON REQ Typ 2, Regionen separat per Typ 1. DIRECT Zero Hop ist verbindlich. [Pfadsicherung](app/src/main/java/de/meshcore/pocketmonitor/protocol/DiscoverPath.kt) vor und nach temporärer Änderung prüfen. Nach Trennung erst beim nächsten bewussten Abruf wiederherstellen. HF-Diagnose auf M1 und T1000-E testet der Nutzer. Bedeutung einzelner HF-Felder und Kürzung langer Antworten bleiben offen. Frühere positive Rückmeldungen zu TCP, vContact, Repeater-CLI und Kartenbedienung erhalten. Weitere ältere Themen stehen im [Projektstand](PROJECT_STATUS.md).

## Leitlinien und verbleibende Risiken

- BLE und TCP teilen sich die serielle Sitzung. Transportabschluss, Firmware-Annahme und Funkantwort getrennt behandeln. Bei Repeater- und Room-Login sowie Status fehlen eindeutige Anfrage-Tags. Späte Antworten desselben Ziels können mehrdeutig sein. Pfade vor Anfragen rücklesen und CLI-Befehle nach Timeout nur auf erneute Bedienaktion senden. [Entwicklungsregeln](AGENTS.md)
- Der [Nachrichtenabruf](docs/message-sync.md) wartet auf Writer-Identifikation und alle offenen Commits. Ein Prozessabbruch nach Entnahme aus der Firmware-Queue kann Nachrichten verlieren. Ohne Anfrage-ID bleiben verspätete Antworten während eines neuen Abrufs mehrdeutig. Beim Restore die gesamte Writer-Kette und unbestätigte Scope-Markierungen beider Datenbestände erhalten.
- Ungelesene Unterhaltungen zuerst, getrennte Sortiermodi, Favoriten über vollständige Schlüssel desselben Companions. Scrollanker, numerische dB-Werte neben Balken und alle gemeldeten Temperaturen in Empfangsreihenfolge erhalten. [Telemetrie](app/src/main/java/de/meshcore/pocketmonitor/protocol/TelemetryQuery.kt)

Vor APK-Wechsel Ziel und Signatur prüfen. Erste Aussendungen brauchen eine bewusste Bedienaktion. Zugangsdaten, private Schlüssel und echte Chatdaten bleiben aus Git, Doku und Prüfbelegen. [Projektregeln](AGENTS.md)
