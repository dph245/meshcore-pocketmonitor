# MeshCore PocketMonitor – Projektstand

Stand 27. Dezember 2026. Die App-Version ist
`0.4.18` mit `versionCode` 23. Versionsname und Buildnummer stehen im
Verbindungstab, der Versionsname steht auch im APK-Dateinamen. Die
dauerhaften Entwicklungs- und Prüfregeln stehen in [AGENTS.md](AGENTS.md).

## Skyplot im GPS-Tab in 0.4.18

Release mit R8 und lokalem Testschlüssel auf dem Moto G77 über 0.4.17 installiert. Signatur, APK-Hash und Kaltstart geprüft. 229 Release-JVM-Tests bestanden. Lint meldet sieben Warnungen und einen Hinweis.

Die App erkennt `gps sky` Format 1 und `gps quality` getrennt anhand der lokalen
Antworten. Sie lädt bis zu 16 Seiten mit je vier Satelliten. Zu einer
Momentaufnahme gehören der Zeitpunkt des Abrufs und das Datenalter bei
Aufnahme. Ein neuer Abruf ersetzt die Anzeige auch bei leerem Standby-Ergebnis.
Die aufklappbare Liste zeigt Signalwerte auf einer Skala von 0 bis 99.
Offene Kreise und Striche kennzeichnen fehlende Werte. Die Auswahl im
Diagramm und in der Liste verwendet System und PRN.

Die getestete sky7 basiert auf ZInkCore 1af85242 mit den Erweiterungen aus 247a413b.
Die JVM-Tests prüfen unter anderem sieben zusammengehörige T1000-E-Seiten
mit 28 Satelliten sowie falsche IDs, fehlende Seiten und Status-Fallbacks.
Die Nutzerbilder vom Moto G77 zeigen vier Konstellationen vor dem Fix
(25 gemeldet, 10 mit Signalwert) und im Standby (29 gemeldet, 15 mit
Signalwert, 9 im Fix). Offen bleiben die ausgeklappte Liste, Auswahl,
Schriftgrößen und Live-Abrufe über BLE und TCP mit parallelem Nachrichtenabruf.

## GPS-Diagnose in 0.4.17

Der sechste Haupttab liest die lokale CLI ab Companion-Protokoll 14. Beim
Öffnen und manuellen Aktualisieren prüft er die Antwortformate. Live wiederholt
er erkannte Abfragen mit 2, 5, 15 oder 30 Sekunden Pause. Die letzten 60
Messpunkte und Rohantworten der letzten Runde bleiben nur im geöffneten Tab.
Die beobachtete Wartezeit bis zum Fix hängt vom Abfragetakt ab. Die Firmware
liefert ihre eigene Fixdauer mit `gps fix_stats`, sofern unterstützt.

Quellvergleich mit MeshCore `26079dea`, ZephCore `de9471b` und `7ba0f93`
sowie ZInkCore `1af85242`. Die Satellitenaufteilung benötigt einen passenden
Build und Modulbericht. Die App ändert weder GPS noch Modulkonfiguration.
Offen bleiben Anzeige und Bedienung am Moto G77, reale CLI-Antworten über
BLE und TCP, Standby, Fixwechsel und Nachrichtenabruf während der Live-Anzeige.

## ANON REQ im Kontaktbuch in 0.4.16

Unter **Kontakte → Repeater** lassen sich Name und Eigentümerinfo gemeinsam sowie Regionen separat ohne DISCOVER abrufen. Der Kontakt muss beim frischen Lesen anhand des vollständigen Schlüssels als Repeater bestätigt sein. Beide Einstiege teilen sich die Prüfung auf DIRECT Zero Hop und die Pfadwiederherstellung.

Debug vor Versionswechsel und R8-Release 0.4.16 jeweils mit 219 bestandenen JVM-Tests, keine übersprungen. Lint jeweils mit 0 Fehlern, 7 Warnungen und 1 Hinweis.

Moto G77 nach Zertifikatsvergleich mit lokalem Debugschlüssel von 0.4.15 auf 0.4.16 aktualisiert. Installierte APK bytegleich zurückgelesen, SHA-256 `af2b003243d106a5c33d0d52498dedd37f22caa6fa03884fd05e69aea7f0e947`. MainActivity kalt in 787 ms gestartet. Keine SQLite-Instrumentierung, BLE-Simulation, Emulator- oder Funkprüfung für diese Änderung. Offen bleiben Dialogbedienung und reale Pfadwiederherstellung nach Erfolg, Timeout und Verbindungsabbruch.

## HF-Diagnose in 0.4.15

Die [Live-Ansicht](README.md#hf-diagnose) nutzt die serielle Companion-CLI. MeshCore `26079dea` spiegelt das CLI-Präfix auch bei unbekannten Kommandos. ZephCore `de9471b` belegt CAD-Format, Fehlalarme pro Probe und Sampler-Zähler r/b/a/d. Dieser Quellstand belegt weder die beiden neueren Befehle noch die Bedeutung von c/l. Für diese Erweiterungen dienen die bereitgestellten M1- und T1000-E-Ausgaben als Formatbeleg. Das lokale Antwortformat hat keine Fortsetzung für abgeschnittene Frames.

`HfSession` prüft die drei Befehle einzeln. Eine erfolglose Ersterkennung bleibt bis zur nächsten Verbindung aus der Aktualisierung ausgeschlossen. Bei unklarem seriellem Timeout sperrt die bestehende Sitzung weitere Kommandos einschließlich des Nachrichtenabrufs bis zur Neuverbindung. `HfSample` trennt Messwerte und Abrufzeit von der Darstellung. SQLite-Verläufe, Zeitreihen, Gerätevergleiche und Frozen-Backoff-Auswertungen bleiben zurückgestellt.

Debug vor der Versionserhöhung und R8-Release 0.4.15 jeweils mit 217 bestandenen JVM-Tests, keine übersprungen. Lint meldet jeweils 0 Fehler, 7 Warnungen und 1 Hinweis. Sieben HF-Tests prüfen die Geräte-Fixtures, Varianten und Grenzfälle, lokale Frames, Teilunterstützung, Sitzungswechsel, simulierten Antwortausfall und verspätete Antworten. Kein realer Timer- oder Transporttest. Keine SQLite-Instrumentierung, BLE-Simulation, Emulatorprüfung oder HF-Aussendung für diesen Arbeitsstand.

Moto G77 mit übereinstimmendem lokalem Android-Debugzertifikat von 0.4.14 auf 0.4.15 (Build 20) aktualisiert. Installierte APK bytegleich zurückgelesen, SHA-256 `0d05477d1e874cd4733eb3d6e360b099f932b576880647d2d1b29b3002cdd41f`. MainActivity erfolgreich kalt gestartet (613 ms). Die HF-Diagnose prüft der Nutzer.

Offen bleibt die Geräteabnahme mit beiden Firmwarefamilien über BLE und TCP. Auf Sichtbarkeit, gekürzte Antworten, parallelen Nachrichtenempfang und das Ende des 60-Sekunden-Abrufs beim Schließen und im Hintergrund achten.

## DISCOVER in 0.4.14

Je 210 JVM-Tests in Debug und Release bestanden. Lint meldet je 0 Fehler, 7 Warnungen und 1 Hinweis. Release-APK auf dem Moto G77 als Update installiert, bytegleich geprüft und MainActivity gestartet. Funkversuche mit Pfadwechsel und manueller Speicherung stehen aus.

Die Abfrage erkennt Zero Hop bei 1–3 Byte Hash-Breite. Für bekannte Repeater mit Flood oder Zwischenstationen sichert die App den Kontaktpfad lokal pro Companion und Repeater. Sie setzt Zero Hop und prüft den Kontakt vor der ANON REQ. Bei Antwort, Ablehnung oder Funk-Timeout liest sie den Kontakt frisch, stellt nur den Pfad wieder her und prüft ihn erneut. Einen zwischenzeitlich anderen Mehrhop- oder Flood-Pfad lässt sie stehen. Bei Trennung oder unklarem seriellem Zustand kann Zero Hop auf dem Companion verbleiben. Der nächste manuelle Abruf desselben Ziels prüft die Sicherung und führt gegebenenfalls nur die Wiederherstellung aus. Für eine neue Funkabfrage anschließend erneut tippen.

Beim manuellen Speichern schlägt die App ohne abgerufenen Namen die ersten acht Hex-Zeichen des Schlüssels vor. Auch einen temporären Typ-0-Eintrag kann sie nach vollständigem Listenabgleich auf ausdrücklichen Tastendruck beschreiben. Bei MeshCore `26079dea` kann das einen reservierten Platz belegen, der in der normalen Liste fehlt. Nach dem Firmware-OK prüft die App Schlüssel, Typ, Name und Zero Hop per Einzelabfrage und über die vollständige Liste. Nur beide Treffer zusammen bestätigen die Aufnahme. Die Beständigkeit nach Neustart ist damit nicht geprüft.

Der Nutzer bestätigte vor 0.4.14 bei mehreren Repeatern den Abruf von Name, Eigentümerinfo und Regionen. Er meldete die Neustartsperre beim Speichern und die Pfadsperre bei bekannten Repeatern. Die konkrete Codierung ihrer Pfade ist unbekannt. Die Rückmeldung belegt noch keine Pfadwiederherstellung oder Speicherung mit Build 19.

## DISCOVER in 0.4.13

Release-Build, 203 JVM-Tests und Release-Lint erfolgreich. Auf dem Moto G77 als Update installiert, APK bytegleich geprüft und MainActivity gestartet. Der Funk-Test steht aus.

Eine direkte ANON REQ vom Typ 2 liefert Name und Eigentümerinfo zusammen. Bei leerer Eigentümerinfo bleibt der Name erhalten und der Dialog zeigt „Keine Angabe“. Die Regionen werden separat mit Typ 1 abgerufen.

Die Aufnahme ins Kontaktbuch erfolgt nur auf Tastendruck. Ist der vollständige öffentliche Schlüssel bereits im Kontaktbuch desselben Companions vorhanden, bleibt „Als Repeater speichern“ sichtbar und deaktiviert.

## DISCOVER-Details in 0.4.12

Release-Build, 202 JVM-Tests und Release-Lint erfolgreich. Auf dem Moto G77 als Update installiert, APK bytegleich geprüft und MainActivity gestartet. Der Funk-Test steht aus.

Ein Tipp auf einen Repeater öffnet die Detailansicht. Nach Ende des Antwortfensters sind zwei getrennte Funkabfragen möglich. Der Abruf setzt denselben Companion, Protokoll ab 13, einen vollständigen Schlüssel und einen direkten Pfad ohne Zwischenstation voraus. Die Angaben bleiben im Arbeitsspeicher beim Suchlauf. Der Repeater meldet die für Flood freigegebenen Regionen, soweit sie in die Antwort passen. Der Kontaktname ist editierbar. Neue Repeater werden mit direktem Null-Hop-Pfad angelegt und über die Kontaktliste geprüft.

Bei MeshCore `26079dea` legt `CMD_SEND_ANON_REQ` für unbekannte Ziele temporäre Einträge an. `lookupContactByPubKey` findet sie, `startContactsIterator` überspringt sie. Solange ein solcher Eintrag existiert, würde `CMD_ADD_UPDATE_CONTACT` nur den reservierten Platz ändern. Daher blockierte 0.4.12 das Schreiben in diesem Fall. Ab 0.4.14 gilt die oben beschriebene zweistufige Prüfung.

## CLI-Eingabe in 0.4.11

Das gemeinsame [Befehlsfeld](app/src/main/java/de/meshcore/pocketmonitor/ui/CompanionTerminal.kt) für Companion und Repeater ergänzt die bestehende Compose-Einstellung `autoCorrectEnabled = false`. Beim Aufbau der Eingabeverbindung entfernt es in Androids `EditorInfo` das Flag `TYPE_TEXT_FLAG_AUTO_CORRECT` und setzt `TYPE_TEXT_FLAG_NO_SUGGESTIONS`. Die Tastatur-App entscheidet, ob sie diese Vorgaben berücksichtigt. Chatfelder, Befehlsverlauf und Senden-Taste bleiben unverändert.

## Adaptive Nachrichteneingabe in 0.4.10

Im Kanalchat stehen Eingabefeld und „Senden“ bei ausreichender Breite nebeneinander. Bei knapper Breite nutzt das Feld die ganze Zeile. Bytezähler und „Senden“ stehen dann darunter. Damit bleibt der Platzhalter „Nachricht“ auch bei 240 dp und 150 % Schrift einzeilig.

Privat- und Roomserver-Chats verwenden bei Bedarf eine kompaktere Feldbeschriftung. Bytezähler, Beschäftigt-Status und Versandoptionen können auf mehrere Zeilen ausweichen. `StableStatus` reserviert auch im Leerlauf Platz für „Companion beschäftigt“.

## Chat-Paging in 0.4.10

Im Kanalchat bleibt die Navigationszeile auch bei nur einer Seite sichtbar. Die App misst die Texte bei der aktuellen Schriftgröße. Bei knappem Platz wird „Seite 1 von 251“ zu „1 / 251“. Reicht die Breite weiterhin nicht aus, ersetzen Pfeile die Schaltflächentexte „Neuere“ und „Ältere“. Für Screenreader bleiben die vollständigen Bezeichnungen hinterlegt.

Die Seitengröße bleibt bei 200 Nachrichten. Ältere Seiten behalten ihren Cursor bei neuen Eingängen. Die Gesamtzahl bezieht sich auf den bisherigen Navigationspfad und kann sich bei der Rückkehr zur neuesten Seite ändern.

Die Historie speichert die letzte Seitenzählung für Companion, Unterhaltung, Cursor, Sortierung und Seitengröße zwischen. Unverwandte Funkframes und Nachrichten anderer Kanäle lösen keine neue Zählung aus. Schreibvorgänge für die betroffene Unterhaltung, Bereinigungen und Restore verwerfen den gespeicherten Wert. Privat- und Roomserver-Chats behalten ihre bisherige Navigation ohne Seitenzählung.

## Gerätekontakt in 0.4.9

Bei ZInkCore und ZephCore gleicht PocketMonitor vor dem Kontaktabruf die Uhrzeit ab. Für den heuristisch erkannten vContact folgen Vorschau und Verlauf der lokalen Einfügereihenfolge. Die Originalzeitstempel und die Sortierung aller anderen Chats bleiben erhalten.

Der Nutzer hat den vContact im Praxistest bestätigt. Auch die SQLite-Prüfung der lokalen Sortierung bestand auf dem Moto G77.

## Auditkorrekturen in 0.4.8

- Der [Nachrichtenabruf](docs/message-sync.md) wartet auf die Writer-Identifikation und alle offenen SQLite-Commits, auch nach einem Sitzungswechsel. Ein vor dem Antwort-Timeout empfangenes `MSG_WAITING` löst nach Verarbeitung des verspäteten Eintrags oder einer gültigen Leerantwort genau einen Folgeabruf aus. Ohne Anfrage-ID bleibt die Zuordnung verspäteter Antworten bei einem bereits laufenden neuen Abruf mehrdeutig.
- Beim App-Restore wartet PocketMonitor auch auf Writer aus Sitzungen ohne Geräteidentifikation. Unbestätigte Scope-Overrides aus lokaler Historie und Sicherung bleiben pro Companion erhalten. Ab Protokollversion 8 setzt die App sie beim Verbindungsaufbau zurück und löscht die Markierung erst nach Schreibbestätigung und gültigem `OK`.
- Die Initialisierung prüft die Mindestlänge von `DEVICE_INFO` anhand von Protokollversion und Transportbudget.
- Manuelle TRACE-Antworten gelten ab der Deadline als verspätet, auch wenn Android den Timer noch nicht ausgeführt hat. Die [Messhistorie](docs/trace-series.md) trennt den Anteil beantworteter gespeicherter Versuche von der Zahl der vom Companion angenommenen Aufträge.
- DISCOVER hält die letzten 20 Läufe mit jeweils bis zu 256 Antwortzeilen im Speicher. Weitere Antworten werden gezählt. Das RX-Journal bleibt unabhängig davon.

## Implementiert

| Bereich | Funktionsumfang |
| --- | --- |
| Verbindung | BLE/Nordic UART mit Gerätewahl sowie MeshCore-TCP mit IP-Adresse, Port und schaltbarer Wiederverbindung. Gemeinsame Companion-Initialisierung, Kontaktabgleich und Telemetrie. Die Anzeige enthält die Firmwarebezeichnung und alle lokal gemeldeten Temperaturen. Die Telemetrieantwort kann auch GPS-Daten enthalten und bleibt im privaten RX-Journal. Der Foreground-Service hält beide Transporte im Hintergrund, kann nach einem Abbruch erneut verbinden und meldet neue Nachrichten. Explizites Trennen beendet auch geplante Wiederverbindungen. |
| Packet Radio | Unter „Verbindung → Packet Radio“ eigener KISS-over-BLE-Client für ZInkPacket mit Scan, eigener Rufzeichen-/SSID-Einstellung, AX.25-UI-Monitor und Textversand sowie Modulo-8-Verbindungsdialog (MAXFRAME 1) direkt oder über VIA. [Bedienung, Firmware-Vertrag und Geräteabnahme](docs/packet-radio.md) |
| Live-Funk und Rohdaten | MeshCore-v1-Decoder, Signalwerte, Pfade, Vergleichskennung und vollständiger Hexdump. Unbekannte und beschädigte Frames bleiben in Rohdaten sichtbar. Pausieren friert die Ansicht ein, während der Empfang weiterläuft. Der Repeater-Tab zählt zugeordnete lokale Empfänge aus den letzten 30 Sekunden und zeigt auch unbekannte oder mehrdeutige Präfixe. Live-Funk und „Letzte 30 Sekunden“ zeigen neben dem SNR-Wert ein bis drei farbige Balken. Das Fenster ist an die aktuelle Companion-Sitzung gebunden. |
| Lokale Historie | SQLite mit Schema 11, TSV-Import und indiziertem Paging. Unter „Verbindung → Funkaufbewahrung“ lässt sich das maximale Alter empfangener Funkpakete für alle Companions auf 1–30 Tage einstellen. Standard sind 30 Tage. Für sonstige RX-Einträge und eigene Sendevorgänge gelten 30 Tage. Offline-Auswahl pro Companion anhand seines Public Keys. Bis zu 500 Zeilen pro Seite in Live-Funk und Rohdaten, bis zu 200 Nachrichten im Chat. Die Historie unterscheidet Funkempfang, Abholung aus der Companion-Warteschlange und eigene Sendevorgänge. |
| Datenbankgröße | Der Verbindungstab zeigt die Größe der lokalen SQLite-Datenbank samt WAL und SHM. Kanal- und Privatnachrichten aller lokalen Companion-Historien können nach Altersgrenze gelöscht werden. Die App verdichtet danach die Datenbank und erhält die Rohframes. |
| Kanäle | Aktive Slots und archivierte Verläufe, öffentliche GRP_TXT-Dekodierung in Live-Funk, lokale Kanalhistorie einschließlich entschlüsselbarer privater Kanäle. Kanalverwaltung mit Hinzufügen und Entfernen. Empfangene Kanalnachrichten zeigen den Scope des ersten noch gespeicherten Funkframes. Langdruck auf archivierte Kanäle erlaubt Wiederaufnahme mit passendem Schlüssel oder bestätigtes Löschen des lokalen Chats. Langdruck auf empfangene Nachrichten bietet Antworten per Erwähnung, Kopieren und Empfangspfade, soweit Funk-RX vorliegt. |
| Gruppenversand | Versand im aktiven Slot, zuletzt gewählter Scope pro Companion und Kanal, persistierte Firmware-Annahme und Sendedetails. „Nochmal senden“ füllt den Editor. Das Repeat-Monitoring ordnet einzeln empfangene Flood-Frames `0x88` mit mindestens einem Hop im Zwei-Minuten-Fenster anhand des verschlüsselten Payload-Digests zu. Die Anzeige nennt RSSI, SNR und den letzten Hop-Präfix. |
| Privatnachrichten | Empfang aus der Companion-Warteschlange, Kontaktwahl und Suche nach Name oder Public Key, Kopieren per Langdruck, Versand mit ACK und lokalem Zustellstatus. Pfad- und Flood-Versuchsbudgets jeweils 1–5, Standard je 3. Einstellbar sind Flood-Scope, optionaler Pfad-Reset für Flood und ein manueller 1-, 2- oder 3-Byte-Pfad. Mehrbyte-Pfade erfordern Companion-Protokollversion 10 oder höher. Repeater und RoomServer bleiben in der Kontaktübersicht, sind im Privat-Tab bei bekanntem Typ ausgeblendet. |
| Roomserver | Eigener Reiter für Room-Kontakte und offline lesbare Beiträge. Manuelle Anmeldung mit Lese- oder Schreibstatus, lokale Abmeldung und Beiträge mit Server-ACK. Automatische und manuelle Routingoptionen wie bei Privatnachrichten. Die Anmeldung nutzt den aktuell im Companion hinterlegten Pfad. Vorschau und Verlauf zeigen bei einem eindeutigen Vier-Byte-Präfix den Namen aus der geladenen Kontaktliste. |
| Lesestatus und Bedienung | Icon-Tabs mit Langdruckbeschriftung und Accessibility-Semantik, eigener Verbindungstab, gut lesbare Chattexte und ein kompakter Sync-Indikator am aktiven Nachrichtentab. Rote Punkte zeigen ungelesene Unterhaltungen für die gewählte Historie. Beim Öffnen werden auch ältere ungelesene Seiten bis zur erfassten ID als gelesen markiert. „Alle als gelesen markieren“ umfasst aktive sowie archivierte Kanäle und unbekannte Slots desselben Companions. Privat- und Room-Nachrichten behalten dabei ihren Lesestatus. Kanäle, Privat und Roomserver lassen sich separat alphabetisch oder nach letztem Eingang sortieren, jeweils mit ungelesenen Unterhaltungen zuerst. In Privat und Roomserver stehen die Favoriten innerhalb der ungelesenen und gelesenen Unterhaltungen jeweils oben. |
| DISCOVER und TRACE | Manuelles Zero-Hop-DISCOVER mit Tag, Antwortfenster, getrennten SNR-Werten und farbigen Balken für RX und TX sowie RSSI. Verspätete Antworten bleiben beim zugehörigen Lauf, Mehrfachempfänge bleiben sichtbar. TRACE unterstützt 1, 2 und 4 Bytes pro Hop, Repeater-Auswahl, manuelle Hex-Präfixe, gespiegelten Rückweg und SNR je Hop. Bei Einzelversuchen bleibt die Anzeige sitzungsbezogen. Persistente Strecken-Presets und Messreihen mit 1, 2, 3, 5 oder 10 Versuchen sind nach Companion getrennt. Die Messhistorie zeigt Funkparameter beim Start, Versuchsergebnisse und SNR-Statistik je Pfadposition. [TRACE-Messreihen](docs/trace-series.md) |
| Repeater-Fernverwaltung | Unter „Nachrichten“ im Tab neben „Roomserver“. Die durchsuchbare Repeater-Liste zeigt Favoriten zuerst. Die Vollbildansicht bietet Anmeldung, Status und Nachbarseiten über BLE oder TCP. Pro Companion und Repeater stehen AUTO, manuelle Direct-Pfade, getrennte Retry-Budgets und ein optionaler Flood-Fallback zur Verfügung. Die App zeigt die bestätigte Rolle, Statuswerte und eine Nachbartabelle mit Präfix, Alter und SNR-Balken. Für bestätigte Admins gibt es ein Vollbildterminal mit Befehlsverlauf und einem Funkversuch pro Bedienaktion. Referenz ist MeshCore `26079dea`. |
| Server-Passwörter | Repeater- und Roomserver-Passwörter lassen sich nach bestätigter Anmeldung freiwillig verschlüsselt auf dem Gerät speichern. Gespeicherte Passwörter werden verdeckt vorausgefüllt und können im Anmeldedialog gelöscht werden. |
| Companion-Verwaltung | Kontaktübersicht und -verwaltung, gespeicherter Standard-Scope, lokales CLI-Terminal, Zero-Hop-/Flood-Advert sowie Position und Advert-Standorteinstellungen. Unter „Funkeinstellungen“ lassen sich Multi-ACKs (0/1) und die Pfad-Hash-Länge (1–3 Byte) ändern. Die App liest die Werte nach dem Schreiben vom Companion zurück. „Position auf der Karte“ bietet im fast bildschirmfüllenden Dialog Zoomen, Verschieben und einen Marker. „Übernehmen“ füllt die Felder. Erst „Speichern“ überträgt die Koordinaten an den Companion. Kacheln kommen von OpenStreetMap und können lokal im HTTP-Cache liegen. |
| Manuelle Sicherungen | Passwortgeschützte App-Sicherung mit SQLite-Historie und App-Einstellungen. Separates Companion-Setup über BLE/TCP mit optionalem, firmwareabhängigem Identitätsumzug. Die App zeigt vor dem Restore den Umfang und prüft Companion-Schreibvorgänge durch Rücklesen. |

## Ausgewählte historische Meilensteine

- `6f04b8b` bis `28ee35d` (10.–11. November) legten BLE und das bytegetreue Journal an und ergänzten Paketdekodierung, Hop-Auflösung, DISCOVER, öffentliche Kanaltexte und Telemetrie. BLEBeacons war die Vorlage für Android-Grundgerüst und Scan. Companion-GATT und das Wire-Protokoll wurden projektspezifisch implementiert.
- `b453ce9` bis `4d4c0b8` (13.–14. November) brachten die persistente Historie, Offline-Ansichten, Nachrichtenabgleich, Scroll-Optimierungen sowie Group-TX mit Scopes und Repeats.
- `a9a103f` bis `a08b082` (15.–16. November) ergänzten PM-Versand, Repeater-Ansicht, Kontakt- und Chatbedienung sowie die kompakte Icon-Navigation.
- `442783d` und `a8a04ee` (20. November) ergänzten Kanalverwaltung, PM-Routing, CLI, Position und TRACE. `1e91d1f` und `83b9d86` (21. November) brachten Hintergrundempfang und den DISCOVER-Cooldown-Fix. Bei vorzeitig ausgelöstem Timer wird der verbleibende Zeitraum erneut geprüft.
- `c846f51` bis `8363976` (22. November) ergänzten Empfangspfaddetails, Kartenpicker und größeren Kartendialog, einen platzsparenden Sync-Status, Kanal-Langdruckmenüs und das Sammel-Lesen. `eab4bda` und `59bfe3a` hielten die Pflege- und Testgeräte-Regeln in `AGENTS.md` fest.

## Letzter belegter Test- und Gerätestand

- **0.4.14 (Build 19)** wurde auf dem Moto G77 über 0.4.13 installiert. [Prüfstand und offene Funkabnahme](#discover-in-0414)
- **0.4.11 (Build 16)** wurde am 15. Dezember 2026 mit R8 gebaut. Alle 196 Release-JVM-Tests bestanden. Release-Lint meldete 0 Fehler, 6 Warnungen und 1 Hinweis.
- Nach Zertifikatsvergleich wurde die mit dem lokalen Android-Debugschlüssel signierte `pocketmonitor-0.4.11-release.apk` auf dem Moto G77 über 0.4.10 installiert. Die zurückgelesene APK war bytegleich (SHA-256 `dbc62231c795e99a0e701719882f9358fdccdded50e8edb57733c3dad7a8279d`). Android bestätigte den Kaltstart der `MainActivity` in 490 ms. Die Eingabe mit der Gerätetastatur in beiden CLIs ist noch offen.

### Release 0.4.10

- **0.4.10 (Build 15)** wurde am 15. Dezember 2026 mit R8 gebaut. Alle 196 Release-JVM-Tests bestanden. Release-Lint meldete 0 Fehler, 6 Warnungen und 1 Hinweis.
- Nach Zertifikatsabgleich wurde die mit dem lokalen Android-Debugschlüssel signierte `pocketmonitor-0.4.10-release.apk` auf dem Moto G77 per Update über 0.4.9 installiert. Die zurückgelesene APK war bytegleich (SHA-256 `5e5db6acb09485526a62c6f87814a8c78344403b4cac108c93fd4d598d028de6`). Android bestätigte den Kaltstart der `MainActivity` in 599 ms.

### Prüfungen vor dem Release 0.4.10

- **0.4.9 (Build 14)** wurde als Release auf dem Moto G77 installiert und gestartet. 196 Release-JVM-Tests und Lint bestanden.
- Im **Entwicklungsstand mit Chat-Paging** bestanden alle 196 Debug-JVM-Tests. Der vollständige Standardlauf von `HistoryInstrumentation` meldete auf dem Moto G77 unter der separaten App-ID `de.meshcore.pocketmonitor.historycheck14` **PASS**. Er umfasste auch SQLite-Migration, Companion-Isolation, Nachrichtenabgleich, verschlüsselten Backup-Restore sowie Companion-Setup und TRACE-Serien über simuliertes TCP auf localhost.
- Die SQLite-Regressionstests prüften 200, 201, 400, 401 und 50.001 Nachrichten, gleiche Zeitstempel ohne Lücken oder Dubletten, einen neuen Eingang bei geöffneter älterer Seite und die Rücknavigation nach automatischer Bereinigung. Der Zähler für SQL-Seitenzählungen blieb nach einem unverwandten Funkframe und einer Nachricht in einem anderen Kanal unverändert.
- Der frühere Abbruch in `verifyPrivateContactFilter` ist behoben. Der Test prüft für einen Room-Beitrag zwei verknüpfte Queue-Einträge und null Funkempfänge. Beide TCP-Fixtures prüfen die lokale Temperaturabfrage `27 00 00 00` (hex) und antworten mit dem eigenen Schlüsselpräfix und 25,0 °C. BLE-Simulation, Dauerbetrieb und realer LoRa-Funk waren nicht Teil dieses Laufs.

### Abnahme der Nachrichteneingabe auf dem Moto G77

Die separate Debug-App `de.meshcore.pocketmonitor.composercheck14` prüfte die produktiven Eingabekomponenten mit synthetischen Companion-Zuständen und deaktivierter Übertragung. **Alle 99 Prüffälle bestanden** bei Standardbreite mit 100 % Schrift sowie bei 320 und 240 dp mit jeweils 150 % Schrift. Geprüft wurden leere, kurze und mehrzeilige Entwürfe, Offlinebetrieb, Byte-Limit und Überschreitung, manuelles Routing bei Privat- und Roomserver-Chats sowie fehlende Schreibrechte im Room.

In allen neun Kombinationen aus Chatart und Breite blieben beim Wechsel zwischen frei und beschäftigt der Fokus, die geöffnete Bildschirmtastatur und die Positionen von Eingabefeld und Senden-Button erhalten. Während der Beschäftigung war „Senden“ gesperrt. Bei 240 dp konnten lange Scope-Namen und „Versand · MANUELL“ weiterhin lesbar umbrechen.

Der reguläre Debug-Build und 196 JVM-Tests bestanden. Android Lint meldete 0 Fehler, 6 Warnungen und 1 Hinweis. Die vollständige Chatansicht mit realem Companion und LoRa-Funk war nicht Teil dieser Prüfung. Die Test-App wurde entfernt. Die Prüfsumme der Haupt-APK blieb unverändert.

### Abnahme der Kanalnavigation auf dem Moto G77

Die separate Debug-App `de.meshcore.pocketmonitor.pagingbench14` verwendete den produktiven `ChannelView` mit synthetischen SQLite-Daten. Die adaptive Navigation bestand die Sicht- und Bedienprüfung in Standardgröße sowie bei 320 und 240 dp mit jeweils 150 % Schrift. Bei 320 dp blieben „1 / 2“ und „1 / 251“ vollständig lesbar. Bei 240 dp funktionierte das Blättern in beide Richtungen mit Pfeilen. Beim Übergang von 200 auf 201 Nachrichten und beim Blättern blieb der Bereich mit Scope und Eingabefeld bei 320 dp pixelgleich.

Die Tabelle zeigt die mediane Lesezeit über das ViewModel für 200 Nachrichten aus einem Verlauf mit 50.001 Einträgen. Pro Fall und Stand liefen 25 Abrufe. Bei allen Cache-Treffern entfiel die SQL-Zählung.

| Abruf | Vor der Anpassung (`6a4674d`) | Adaptive Navigation |
|---|---:|---:|
| Seite 1 mit Neuzählung | 14,33 ms | 14,52 ms |
| Seite 1 mit Cache | 3,83 ms | 3,99 ms |
| Seite 2 mit Neuzählung | 21,07 ms | 21,25 ms |

Die Scrollmessung mit Android `gfxinfo` erfolgte auf `6a4674d` vor der UI-Anpassung. Bei identischen Gesten in je drei Durchläufen meldete Android für 200 Nachrichten 4 von 1.454 Frames als ruckelnd (0,28 %) und für 50.001 Nachrichten 2 von 1.434 (0,14 %). Der Median der P95-Framezeiten lag bei 31 bzw. 25 ms. Bei zwölf Seitenwechseln waren es 1 von 1.684 Frames (0,06 %), P95 13 ms und P99 73 ms.

TalkBack, R8-Release und reale Funklast waren nicht Teil der Prüfung. Die Test-App wurde entfernt. Die Prüfsumme der Haupt-APK blieb unverändert.

### Frühere Prüfungen

- **0.4.8 (Build 13)** enthält die acht Auditkorrekturen einschließlich der nachträglich geprüften Randfälle. Beim Abschlussaudit bestanden jeweils 190 JVM-Tests in Debug und Release. Lint meldete je Variante 0 Fehler, 5 Warnungen und 1 Hinweis. Nach der Versionserhöhung liefen R8-Release-Build, Release-Tests und Release-Lint erfolgreich.
- Nach Zertifikatsvergleich wurde die lokal mit dem Android-Debugschlüssel signierte Release-APK auf dem Moto G77 über 0.4.7 installiert. Die zurückgelesene APK war bytegleich (SHA-256 `2ada97a3ccb068fa24d89cc64dd41ce11928e4c042a2014b5164782cd391449b`). Android meldete einen erfolgreichen Kaltstart in 591 ms.
- Die Android-Instrumentierung wurde kompiliert. SQLite-Instrumentierung, BLE-Simulation, Dauerbetrieb und LoRa-Funk wurden für diesen Stand noch nicht praktisch geprüft.

- 0.4.7 (Build 12) enthält Nachbartabelle, Repeater-Routing mit Retries und Flood-Fallback sowie die Repeater-CLI. Der R8-Release-Build und 166 JVM-Tests waren erfolgreich. Release-Lint meldet 0 Fehler, 5 bestehende Warnungen und 1 Hinweis. Nach Zertifikatsabgleich auf dem Moto G77 über 0.4.6 installiert. Android meldete 0.4.7 (Build 12), die zurückgelesene APK war bytegleich und `MainActivity` startete kalt.
- Praxisfreigabe für 0.4.7: Der Nutzer hat Repeater-CLI, Routing und Nachbarliste erfolgreich getestet und freigegeben. Einzelne Firmwarestände, Routen, Wiederholungen und Fehlerfälle wurden dabei nicht separat protokolliert.
- Arbeitsstand mit Repeater-CLI nach 0.4.6. Debug-Build und 166 JVM-Tests erfolgreich, darunter CLI-Frames für alte und V3-Warteschlangen, Zuordnung über Kontakt- und Befehlspräfix sowie der Ausschluss von CLI-Klartext aus dem RX-Journal. Android Lint meldet die bisherigen 5 Warnungen und 1 Hinweis bei 0 Fehlern. SQLite-Instrumentierung, BLE-Simulation, Emulator, Moto G77 und reale LoRa-Übertragung wurden für diesen Arbeitsstand nicht geprüft.
- Arbeitsstand mit Repeater-Routing und Nachbartabelle nach 0.4.6. Debug-Build und 163 JVM-Tests erfolgreich, darunter die Direct- und Flood-Budgets, die Pfadverifikation vor Flood und der Schutz gelernter Pfade in AUTO. Debug-Lint meldet die bisherigen 5 Warnungen und 1 Hinweis bei 0 Fehlern. SQLite-Instrumentierung, BLE-Simulation, Emulator, Moto G77 und reale LoRa-Übertragung wurden für diesen Arbeitsstand nicht geprüft.
- Nach dem Release-Lauf von 0.4.6 meldete der Nutzer, dass sich Repeater-Status und Nachbarliste im Betrieb abrufen ließen. Einzelne Firmwarestände, Routen und Seitenwechsel wurden dabei nicht dokumentiert.
- 0.4.6 (Build 11) enthält den eigenen Tab für die Repeater-Administration und die Favoritensortierung in Repeater-Liste, Privat und Roomserver. Der R8-Release-Build und 161 JVM-Tests waren erfolgreich. Release-Lint meldet 0 Fehler, 5 bestehende Warnungen und 1 bestehenden Hinweis. Das Moto G77 wurde nach Zertifikatsabgleich über 0.4.5 aktualisiert. Version, bytegleiche APK und Kaltstart sind bestätigt. Ein Bedien- oder LoRa-Test für 0.4.6 wurde dabei nicht durchgeführt.
- Favoriten in Privat und Roomserver im Arbeitsstand nach 0.4.5. Debug-Build und 161 JVM-Tests erfolgreich, darunter die Priorität von Lesestatus und Favoriten in beiden Sortiermodi. Debug-Lint meldet 0 Fehler, 5 bestehende Warnungen und 1 bestehenden Hinweis. Geräteprüfung steht aus.
- Repeater-Administration im Arbeitsstand nach 0.4.5 in eigenem Tab neben „Roomserver“. Debug-Build und 160 JVM-Tests erfolgreich, Debug-Lint mit 0 Fehlern, 5 bestehenden Warnungen und 1 bestehenden Hinweis. Bedienung und Darstellung des neuen Tabs auf Android stehen aus.
- 0.4.5 (Build 10) enthält die Repeater-Nachbarliste, die Fokuskorrektur und die optionale Passwortspeicherung. R8-Release-Build und 160 JVM-Tests erfolgreich, Release-Lint mit 0 Fehlern, 5 bestehenden Warnungen und 1 bestehenden Hinweis. Das Moto G77 wurde nach Zertifikatsabgleich über 0.4.4 aktualisiert. Version, bytegleiche APK und Kaltstart bestätigt. Die Geräteprüfung von Nachbarliste, Eingabefokus und Passwortspeicherung steht aus.
- Optionale Server-Passwörter im Arbeitsstand nach 0.4.4. Debug-Build und 160 JVM-Tests erfolgreich, darunter drei Tests für AES-GCM, neue IVs, Bindung an Companion und Ziel sowie beschädigte Datensätze. Debug-Lint meldet 0 Fehler, 5 bestehende Warnungen und 1 bestehenden Hinweis. Android Keystore, Dialogbedienung und Funkanmeldung mit gespeicherten Passwörtern stehen zur Geräteprüfung aus.
- Nachbarliste im Arbeitsstand nach 0.4.4. Debug-Build und 157 JVM-Tests erfolgreich, darunter vier neue Tests für Wire-Format, Seitengrenzen, Tag-Zuordnung und ungültige Antworten. Debug-Lint meldet 0 Fehler, 5 bestehende Warnungen und 1 bestehenden Hinweis. SQLite-Instrumentierung, BLE-Simulation, Emulator, Moto G77 und LoRa wurden für die Nachbarliste noch nicht geprüft.
- Im selben Arbeitsstand bleibt die Repeater-Passworteingabe während des Nachrichtenabrufs editierbar. Der Sendebutton folgt weiterhin der Verfügbarkeit des Companion. Debug-Build, 157 JVM-Tests und Debug-Lint geprüft. Eine Fokusprüfung mit offenem Eingabefeld auf Android steht aus.
- Praxisabnahme für 0.4.4 am 13. Dezember 2026. Der Nutzer meldet zuverlässige Statusabfragen bei allen Repeatern, zu denen er Zugang hat. Einzelne Firmwarestände, Routentypen und Fehlerfälle wurden dabei nicht separat protokolliert.
- In 0.4.4 (Build 9) lassen sich Roomserver- und Repeater-Anmeldung sowie Repeater-Status nach einem Funk-Timeout manuell wiederholen. R8-Release-Build und 153 JVM-Tests erfolgreich, Release-Lint mit 0 Fehlern, 5 bestehenden Warnungen und 1 bestehenden Hinweis. Das Moto G77 wurde nach Zertifikatsabgleich über 0.4.3 aktualisiert. Version, bytegleiche APK und Kaltstart bestätigt. SQLite-Instrumentierung, BLE-Simulation, Emulator und ein erneuter Anmeldeversuch über LoRa stehen aus.
- Repeater-Fernverwaltung in 0.4.3 (Build 8). R8-Release-Build und der vorherige Debug-Build vor der Versionserhöhung waren erfolgreich, jeweils mit 152 bestandenen JVM-Tests. Vier Tests prüfen Login- und Statusframes, die Rechtezuordnung, die Reihenfolge von Schreibbestätigung und Push sowie ungültige Frames und AES-Padding. Beide Lint-Läufe melden 0 Fehler, 5 bestehende Warnungen und 1 bestehenden Hinweis. Auf dem Moto G77 nach Zertifikatsabgleich über 0.4.2 installiert. Version, bytegleiche APK und Kaltstart bestätigt. SQLite-Instrumentierung, BLE-Simulation, Emulator, Repeater-Bedienung und LoRa wurden für diese Änderung nicht geprüft.
- 0.4.2 (Build 7) ergänzt die SNR-Balken in DISCOVER. R8-Release und 148 JVM-Tests erfolgreich, Release-Lint mit 0 Fehlern und 5 Warnungen. Nach Zertifikatsabgleich wurde das Moto G77 von 0.4.1 aktualisiert. Version, bytegleiche APK und Kaltstart bestätigt. Die Sichtprüfung mit DISCOVER-Antworten steht aus. Keine SQLite-Instrumentierung, BLE-Simulation oder Funkversuche für diese Änderung.
- 0.4.1 (Build 6) mit Scope im Kanalchat und SNR-Balken wurde als Debug- und R8-Release-APK gebaut. Je 148 JVM-Tests und beide Lint-Läufe waren erfolgreich. Die Instrumentierungs-APK wurde gebaut. Nach erfolgreichem Signaturabgleich wurde die Release-APK auf dem Moto G77 als Update installiert. Android meldete 0.4.1 (Build 6). Die vom Gerät zurückgelesene APK stimmte bytegenau mit der signierten Release-APK überein. Der Kaltstart war erfolgreich. Die Sichtprüfung im Funkbetrieb und die SQLite-Instrumentierung stehen aus. Keine separate BLE-Simulation oder Funkprüfung für diese Änderungen.
- Packet Radio Sprint 2 (0.4.0, Build 5): Debug- und R8-Release-Build, Android Lint (0 Fehler) und je 147 JVM-Tests erfolgreich. Die Connected-Mode-Drahtwerte wurden mit dem produktiven ZInkPacket-Codec `df146cc` verglichen. Installation nach Zertifikatsprüfung, bytegleiches Rücklesen und Kaltstart auf dem Moto G77 bestätigt. Über Heltec V3 und T1000-E wurde direkt in beiden Richtungen aufgebaut, Text quittiert und per DISC/UA getrennt. Über Funk wurden auch T1-Abfrage, RNR, bytegleiche Wiederholung, Duplikatunterdrückung, REJ, DM und der vorhandene bidirektionale UI-Frame-Verkehr beobachtet. VIA wurde im JVM-Test geprüft. Für VIA über Funk fehlte ein separater sendender Digipeater. SQLite-Instrumentierung und separate BLE-Simulation gehörten nicht zu diesem Prüflauf. [Funkabnahme](docs/packet-radio-rf-acceptance.md#connected-mode-040)
- Funkabnahme 0.3.0 am 11. Dezember: Moto G77 mit Heltec V3 per BLE-KISS und T1000-E mit ZInkPacket `df146cc` per USB-KISS. Bei 869,525 MHz, 62,5 kHz, SF8, CR 4/8 und deaktiviertem RX-Duty-Cycling wurden je zwei AX.25-UI-Frames pro Richtung am Empfänger nachgewiesen. Je ein Frame pro Richtung lief nach Trennung und Wiederverbindung des KISS-Clients. [Funkabnahme](docs/packet-radio-rf-acceptance.md)
- Packet Radio Sprint 1: Debug- und R8-Release-Build, Android Lint ohne Fehler und je 138 JVM-Tests erfolgreich, einschließlich acht KISS-/AX.25-Tests. Derselbe KISS-/UI-Referenzvektor wurde von den produktiven ZInkPacket-Codecs auf dem Host bytegenau bestätigt. Die signierte Test-APK wurde auf dem Moto G77 installiert, bytegleich zurückgelesen und kalt gestartet. Am echten ZInkPacket-Heltec funktionierten BLE-Scan, KISS-Abo und erneutes Abonnieren nach Trennung. Mit einem BlueZ-Testdienst zeigte die App einen fragmentierten RX-UI-Frame an. Der Testdienst empfing den TX-UI-Frame bytegenau in 20, 20 und 1 Byte. Rufzeichen und SSID überstanden das erneute Öffnen der Ansicht. Die SQLite-Instrumentierung brach in `verifyPrivateContactFilter` (Zeile 640) ab. Ein separat installierter Build von `a3f0cc2` (0.2.1, eigene App-ID für den Vergleich) brach an derselben Stelle ab. Die separate bidirektionale Funkprüfung mit T1000-E steht im Eintrag darüber. [Prüfaufbau](docs/packet-radio.md#geräteabnahme)
- Im Roomserver-Sprint liefen je 129 JVM-Tests, Debug- und Release-Build sowie Android Lint erfolgreich. Der SQLite-Test auf dem Host prüfte Verlaufskategorien, Lesestatus und Room-Zeitstempel. Das Android-Test-APK wurde gebaut. Android-Instrumentierung, Gerätebedienung und der Austausch mit einem Roomserver über LoRa stehen aus.
- Im TRACE-Sprint bestanden je 118 JVM-Tests, Debug- und R8-Release-Build sowie Lint ohne Fehler. Auf dem Moto G77 bestanden die SQLite-Instrumentierung mit TCP-Loopback und der BlueZ-GATT-Test mit absichtlichem Verbindungsabbruch und Wiederverbindung. Die signierte Release-APK wurde mit Dateihash, Kaltstart und geöffneter TRACE-Messhistorie auf dem Moto G77 verifiziert. [Prüfaufbau und Abdeckung](docs/trace-series.md#prüfungen)

- Für die Funkaufbewahrung bestanden je 114 JVM-Tests, die Debug- und Release-Builds und Lint. Die produktive Löschabfrage und die RX-Trigger wurden lokal mit SQLite für 1, 7 und 30 Tage geprüft. Das Android-Test-APK enthält Prüfungen der Altersgrenze und der gesicherten Einstellung. Mangels angeschlossenem Gerät stehen Instrumentierung und Bedienprüfung aus.
- Für die Datenbankbereinigung bestanden je 114 JVM-Tests, Debug- und Release-Build sowie Lint ohne Fehler. Ein lokaler SQLite-Test mit dem App-Schema belegte die Verkleinerung und den Erhalt jüngerer Nachrichten und der Rohframes. Das Android-Test-APK wurde gebaut. Mangels angeschlossenem Gerät stehen Instrumentierung und Bedienprüfung aus.
- Im Backup-Sprint bestanden 109 JVM-Tests je Buildvariante, Debug- und Release-Build sowie Lint ohne Fehler. Auf dem Moto G77 bestand die separat installierte SQLite-Instrumentierung mit verschlüsseltem App-Backup, Restore und beiden Wiederanlaufpfaden. App-Kaltstart und die drei Aktionen im Backup-Dialog wurden auf dem Gerät geprüft. Der TCP-Loopback-Test prüfte Setup-Sicherung, Identitätswechsel und RX-Zuordnung zur neuen Identität. Simuliertes BLE, physische Companions und LoRa wurden dafür nicht verwendet.
- Im TCP-Sprint bestanden 103 JVM-Tests je Buildvariante. Die sechs TCP-Tests prüfen Endpunkte, das Framing, aufgeteilte und zusammenhängende Frames, Fehlergrenzen und Socket-Abbrüche mit einem lokalen Testserver. Der Build erzeugte Debug-, Release- und Android-Test-APK. Debug- und Release-Lint liefen durch. SQLite-Instrumentierung, simuliertes BLE, Moto G77 und LoRa wurden in diesem Sprint nicht ausgeführt.
- Für die Übergabe wurden am 25. November alle 97 Debug-Unit-Tests erneut ausgeführt. Die Gradle-Aufgaben für Debug-APK, Release-APK und Android-Test-APK waren erfolgreich und nutzten vorhandene Build-Ausgaben. Debug-Lint meldete 0 Fehler, 5 Warnungen und 1 Hinweis. Die SDK-Werkzeuge meldeten unterschiedliche SDK-XML-Versionen. Geräte- und Funkprüfungen wurden bei der Übergabe nicht wiederholt.
- Am 22. November bestanden für das Sammel-Lesen der Debug-Build, 97 Unit-Tests, Android Lint und der SQLite-Check. Der spätere Release-Build mit 97 Release-Unit-Tests und Release-Lint wurde mit dem vorhandenen lokalen Entwicklungsschlüssel signiert und als Update auf dem Moto G77 installiert. Dateihash und Start der `MainActivity` wurden geprüft. Dieser Prüflauf umfasste Installation und Start. Ein gesonderter Bediencheck für Sammel-Lesen, Kanalmenüs und den großen Kartendialog wurde damals nicht dokumentiert.
- Frühere Moto-G77-Tests verwendeten einen lokalen BlueZ-Testdienst. Belegt sind unter anderem bytegleiche RX-Notifications in Empfangsreihenfolge, Abgleich und Wiederverbindung nach Unterbrechung, Offline-Historie, Scope-Reset, PM-ACK und Flood-Pfad sowie Hintergrundempfang bei ausgeschaltetem Display mit Benachrichtigung. Bei einem früheren echten Companion wurde nach dem Fix für die Leerantwort `0x0A` der Abgleich ohne Timeout und mit wieder funktionierender Telemetrie beobachtet. Ein neuer PM-Eingang wurde dabei nicht geprüft.
- Die Compose-Scroll-Fixtures und der SQLite-Test deckten getrennt 50.000 synthetische Einträge ab. Der Nutzer empfand den Release mit R8 und Baseline Profile als flüssig und priorisierte danach Funktionen. Die Messungen isolierten den Einfluss von R8, Profil und Warm-up nicht. Framezeiten unter anhaltender realer Funklast sind offen. Im Profiling werden separate App-IDs und Labels verwendet. Messunterlagen bleiben lokal.

## Rückmeldung aus dem Alltag

Am 13. Dezember 2026 berichtet der Nutzer, dass PocketMonitor seine Haupt-App für MeshCore ist und sich im täglichen Funkbetrieb bewährt hat. Die Rückmeldung umfasst auch die TCP-Nutzung mit einem echten MeshCore-Wi-Fi-Companion, bei der bisher keine Auffälligkeiten aufgetreten sind.

Auch die neuere Bedienung hat sich laut Nutzer im Alltag bewährt. Die Rückmeldung bezieht sich auf Kanalverwaltung, Empfangspfad-Dialog, Kartenbedienung und Sync-Indikator. Sie enthält keine Einzelprotokolle zu den genannten Bedien-, TCP- oder Funkabläufen.

## Offene Aufgaben und bekannte Grenzen

- Für den aktuellen Stand ist kein bestätigter offener Regressionsfehler aus Git und den ausgewerteten Chats belegt. Frühere Meldungen zur dauerhaften DISCOVER-Sperre, dem Timeout bei leerer Nachrichtenwarteschlange und dem Scrollsprung durch Statusanzeigen wurden im Code adressiert.
- **Gezielte MeshCore-Funkprüfungen.** Für Group-TX mit tatsächlichem Scope und Repeats, PM-ACK bei Direct und Flood einschließlich längerer Retries, Pfadlernen und Airtime-Grenzen, TRACE-Antworten und DISCOVER nach dem Cooldown-Fix fehlen separate Funkprotokolle. Dasselbe gilt für Repeater-Zuordnung und Hintergrundempfang unter realer Dauerlast. BLE-Simulationen decken die App-Logik ab.
- **Backup-Praxisprüfung.** Companion-Setup und Identitätsumzug mit zwei echten Geräten und den jeweiligen Firmware-Builds prüfen. Die Firmware-Referenz für die Setup-Befehle ist MeshCore `26079dea`.
- **Roomserver-Praxisprüfung.** Zugang mit und ohne Schreibberechtigung, Abruf älterer Beiträge, Direct- und Flood-ACK sowie erneute Anmeldung nach Trennung mit einem echten Roomserver prüfen. Referenz für das Wire-Format ist MeshCore `26079dea`. Die Abmeldung stoppt den lokalen Verbindungszustand des Companion. Bereits empfangene Beiträge können weiter aus seiner Warteschlange abgeholt werden.
- **Repeater-Fernverwaltung.** Der Nutzer hat Statusabruf, Nachbarliste, Routing und CLI praktisch bestätigt. Offen sind gezielte Prüfungen von Retry- und Fallback-Grenzfällen, leeren Listen, Seitenwechseln und Zugriffsrollen. Die Referenzfirmware kann bei einem falschen Passwort ohne Antwort bleiben.
- **Nachrichtenwarteschlange.** Die Companion-Firmware kann Einträge verlieren, wenn der endliche RAM-Puffer voll ist, der Companion neu startet oder die Verbindung nach Entnahme und vor dem lokalen Commit abbricht. Da Kanalantworten nur den beim Empfang verwendeten Slot nennen, kann eine zwischenzeitlich geänderte Belegung die ursprüngliche Zuordnung erschweren. Reine Abholantworten liefern keine auswertbaren vollständigen Funkpfade. [Abgleich und Protokollgrenzen](docs/message-sync.md)
- **Funkidentität und Zustellung.** Kurze Hop-Präfixe können kollidieren. Gruppen-Repeats sind lokale RX-Treffer. Ein Replay oder ein Teilnehmer mit demselben Kanalschlüssel und identischem Payload kann ebenfalls einen Treffer erzeugen. Für PM kann ein verlorener oder verspäteter ACK zu „Zustellung unbekannt“ führen, obwohl die Nachricht den Empfänger erreicht hat. Umfang und Verhalten der PM-Retries hängen auch von der sendenden Firmware ab. [PM und Live-Repeater](docs/private-send-live-repeaters.md)
- **Privat-Sortierung nach Prozessneustart.** Der frühere Gerätecheck zur unabhängigen Privat-Sortierung ist nicht eindeutig abgeschlossen.

## Angefangene Arbeiten und mögliche Erweiterungen

Offen sind die oben genannten Einzelprüfungen und die Aktualisierung älterer Dokumentation. Eine verbindliche Roadmap oder Freigabe für weitere Funktionen ist aus den verfügbaren Projektinformationen nicht ersichtlich.

Ein früherer lesender Vergleich mit MeshCore für Android v1.51.1 identifizierte folgende mögliche Erweiterungen. Hintergrundempfang und GPS-Positionspicker wurden seit dem Vergleich umgesetzt und sind oben erfasst.

- QR-/Link-Import und Teilen von Kontakten oder Kanälen, Kontaktfavoriten, Aliasse und Mehrfachauswahl. Nachrichten-Volltextsuche, Schnelltexte und Abbruch einer laufenden PM-Versuchsfolge.
- Eigene Kartenansichten für Kontakte, DISCOVER und TRACE, gezielte Kontakt- oder Sensortelemetrie und eine gefilterte Advert-Übersicht. Außerdem Einrichtungsassistent und eigene Funkparameterseiten. USB-Transport ist nicht vorgesehen.

## Empfohlene nächste Schritte

1. Für 0.4.8 zuerst die SQLite-Instrumentierung mit Scope-Restore ausführen. Mit simuliertem Companion langsame Commits, Reconnect und verspätete Leerantworten ohne HF prüfen.
2. Bei einer gezielten Geräteprüfung auf dem Moto G77 die unabhängige Privat-Sortierung nach Prozessneustart nachstellen. Beim Sammel-Lesen aktive und archivierte Kanäle, einen zweiten Companion, eine Privatnachricht und einen neuen Kanaleingang einbeziehen.
3. Für einen beauftragten Funk-Praxistest zwei eigene Companions und mindestens einen bekannten Repeater verwenden. Firmware-Commits, MTU und relevante Funkparameter dokumentieren. Zuerst Group-TX mit Scope und tatsächlichem Empfang am zweiten Knoten prüfen. Danach PM-Routing und ACK, DISCOVER, TRACE sowie Hintergrundempfang bei BLE-Abbruch und Reconnect prüfen.
4. Bestehende Fachseiten bei der nächsten passenden Doku-Änderung mit dem Quellstand abgleichen. Anschließend die nächste Erweiterung nach dem gewünschten Schwerpunkt auswählen. QR-/Link-Austausch bietet sich für den Messenger-Alltag an. Für Repeater-Betrieb wäre Fernverwaltung der größere Ausbau.

## Quellen im Repository

- [README.md](README.md) enthält die ursprüngliche Bedienung, BLE- und Paketformate, Kontaktauflösung, DISCOVER und historische Tests. Der Hinweis auf fehlende Internetberechtigung ist seit dem Kartenpicker überholt. Maßgeblich sind [AndroidManifest.xml](app/src/main/AndroidManifest.xml) und [PositionMapPicker.kt](app/src/main/java/de/meshcore/pocketmonitor/ui/PositionMapPicker.kt).
- [Companion-Historie](docs/companion-history.md), [Nachrichtenabgleich](docs/message-sync.md) und [PM und Live-Repeater](docs/private-send-live-repeaters.md) erhalten die Protokollbegründungen und historischen Versuche. Für das aktuelle Schema gilt [HistoryDatabase.kt](app/src/main/java/de/meshcore/pocketmonitor/rx/HistoryDatabase.kt). PM-Budgets und manuelle Routen stehen in [PrivateSend.kt](app/src/main/java/de/meshcore/pocketmonitor/protocol/PrivateSend.kt) und [PrivateRoute.kt](app/src/main/java/de/meshcore/pocketmonitor/protocol/PrivateRoute.kt). Die älteren Fachseiten nennen noch Schema 3 bzw. PM-Budgets von 1–3.
- `docs/group-tx.md` liegt im bisherigen Arbeitsverzeichnis lokal vor und ist ignoriert. Verweise aus älteren Fachseiten führen in einem frischen Checkout ins Leere. Die für die Übergabe wesentliche Funktionsweise steht oben und in [AGENTS.md](AGENTS.md). Der verbindliche Stand liegt in [GroupSend.kt](app/src/main/java/de/meshcore/pocketmonitor/protocol/GroupSend.kt) und [CompanionConnection.kt](app/src/main/java/de/meshcore/pocketmonitor/ble/CompanionConnection.kt).
