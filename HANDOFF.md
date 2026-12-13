# PocketMonitor · Übergabe vom 13. Dezember 2026

## Stand vor der Übergabe

Branch `main`, HEAD `dcdb758b0d07e94fdb656b225d50dcaacd24c142`. Index und Arbeitsbaum sauber, keine unversionierten Dateien. Der lokale Verweis `origin/main` stimmt überein. Push im Release-Lauf bestätigt, jetzt kein Netzwerkabgleich. Einzige Änderung durch die Übergabe ist die neue unversionierte HANDOFF.md.

## Abgeschlossenes Ziel

[0.4.2 (Build 7)](app/build.gradle.kts) wurde gebaut, auf dem Moto G77 über 0.4.1 installiert, gestartet, committet und gepusht. Kein weiterer Implementierungsauftrag offen. Die globalen Skills handoff und resume liegen außerhalb des Projekts.

- [DISCOVER](app/src/main/java/de/meshcore/pocketmonitor/ui/DiscoverView.kt) zeigt je Repeater RX (Antwort am Companion) und TX (Anfrage am Repeater) getrennt. FlowRow lässt die Gruppen bei Platzmangel umbrechen. Der Nutzer verlangt weiterhin numerische dB-Werte. Eine reine Balkenanzeige entfiel damit.
- [SnrBars](app/src/main/java/de/meshcore/pocketmonitor/ui/SnrBars.kt) hält die Schwellen für DISCOVER, Live-Funk und „Letzte 30 Sekunden“ einheitlich. Bis einschließlich −3 dB ein roter Balken, darüber bis einschließlich 0 dB zwei orange, darüber drei grüne. [Grenzwerttests](app/src/test/java/de/meshcore/pocketmonitor/SnrBarsTest.kt).
- Seit 0.4.1 zeigt der Kanalchat den Scope des ersten noch gespeicherten verknüpften Funkframes. Reine Warteschlangeneinträge erlauben keine Aussage zum Scope. Details in [README](README.md) und [AGENTS.md](AGENTS.md).

## Prüfstand 0.4.2

Vorhandene Belege gelesen, keine neuen Tests gestartet. [Geräteprotokoll und Projektstand](PROJECT_STATUS.md#letzter-belegter-test--und-gerätestand).

| Ebene | Befund |
|---|---|
| Host | R8-Release erfolgreich. [JVM-Ergebnisse](app/build/test-results/testReleaseUnitTest/) mit 148 bestandenen Tests, keine Fehler, Fehlschläge oder übersprungenen Tests. [Lint](app/build/reports/lint-results-release.txt) meldet 0 Fehler, 5 Warnungen in unveränderten Dateien und einen Hinweis. |
| Simulation | Keine BLE-Simulation für diese Änderung. |
| Emulator | Kein Emulatorlauf belegt. SQLite-Instrumentierung für diese Änderung nicht ausgeführt. |
| Hardware | Moto G77 laut Release-Lauf mit passendem Zertifikat aktualisiert. Android meldete 0.4.2 (7), zurückgelesene APK bytegleich, Kaltstart erfolgreich. Keine erneute Geräteprüfung bei der Übergabe. |
| Reale HF | Kein Funkversuch für 0.4.2. Darstellung echter DISCOVER-Antworten und Cooldown nach früherer Korrektur offen. |

[Signierte Testgeräte-APK](app/build/outputs/apk/release/pocketmonitor-0.4.2-release-signed.apk) lokal verifiziert, SHA-256 `8c34c45a1c19512e2ac83569bdaafd32547e11a888ff17302fab900bdc8ef2cc`. Build-Ausgaben und Berichte sind lokal und können durch spätere Builds ersetzt werden.

## Offene Punkte und Empfehlung

Kein bestätigter Regressionsfehler oder blockierender Review-Befund für diese Änderung dokumentiert. Die Geräteinstallation belegt weder die Darstellung bei schmaler Breite noch den Funkempfang. Weitere [offene Prüfungen](PROJECT_STATUS.md#offene-aufgaben-und-bekannte-grenzen) bleiben getrennt.

1. Bei Auftrag zur Sichtprüfung auf dem Moto G77 vorhandene DISCOVER-Ergebnisse nutzen, sofern verfügbar. RX und TX müssen auch bei großer Schrift mit ihrem jeweiligen Zahlenwert und passenden Balken lesbar bleiben.
2. Falls echte Antworten benötigt werden, zuvor den Funkversuch beauftragen lassen. DISCOVER nur bewusst auslösen. Firmwarestand, Transport und Ergebnis dokumentieren. Getrennte SNR-Zuordnung und Ende der Sendesperre prüfen, ohne automatisch erneut zu senden.

Für neue Änderungen, Installationen oder Funkversuche liegt aus dieser Übergabe keine Freigabe vor.
