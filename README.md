# MeshCore PocketMonitor

Native Android-App in Kotlin und Jetpack Compose. Die App verbindet sich per Bluetooth oder TCP mit MeshCore-Companions, protokolliert deren empfangene Frames lokal und zeigt empfangene Funkpakete mit Hop-Namen aus der Kontaktliste. Der Tab **DISCOVER** sucht auf Tastendruck nach direkt erreichbaren Repeatern. Android 8.0 oder neuer, Build mit JDK 17+, Android SDK 36 und dem enthaltenen Gradle-Wrapper.

[Version 0.4.8 (Build 13)](PROJECT_STATUS.md#auditkorrekturen-in-048) verbessert den Nachrichtenabruf, die Wiederherstellung von Scope-Einstellungen und die Auswertung von Funkmessungen.

## Starten

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/pocketmonitor-*-debug.apk
```

Die laufende App zeigt Versionsname und Buildnummer oben unter **Verbindung** an. Die APK-Dateinamen enthalten den Versionsnamen, zum Beispiel `pocketmonitor-0.4.2-debug.apk`.

Die kompakte Icon-Leiste enthält **Live-Funk** (Funkwellen), **DISCOVER** (Lupe), **Nachrichten** (Sprechblase) und **Verbindung** (Zahnrad). Langes Drücken zeigt den Namen; Screenreader lesen die Tab-Namen und ungelesenen Hinweise vor. Auch die Untertabs nutzen Icons. Beim ersten Öffnen erscheint **Verbindung** mit Gerätesuche, Verbinden/Trennen, Kontakten, Akku, Noise Floor und **Display aktiv halten**.

1. Im Tab **Verbindung** startet **Geräte suchen** unter **Bluetooth** einen bis zu zwölf Sekunden langen Scan nach connectable BLE-Geräten, die den Nordic UART Service ankündigen. Unter Android 12+ benötigt die App die Berechtigung für Geräte in der Nähe. Unter Android 8–11 erfordert der BLE-Scan präzisen Standort und einen aktivierten Systemstandort.
2. Gerät im Auswahlmenü wählen und **Verbinden** antippen. Wenn Android eine Kopplung verlangt, den PIN des Companions im Systemdialog eingeben.
3. Nach dem Verbinden lädt die App die Kontakte. **Kontakte** zeigt Namen, Gerätetypen, die ersten drei Bytes der Public Keys und die Anzahl je vorhandenem Typ. **Aktualisieren** liest den gesamten Bestand erneut.
4. **Live-Funk** zeigt die neuesten Funkpakete zuerst. Antippen öffnet die Paketdetails mit Hop-Präfixen, vollständigen Namen, Auflösungsstatus und vollständigem Hexdump. **Rohdaten** zeigt auch Companion-Antworten und unbekannte Events. **Pause** oder Ziehen an der Liste friert den sichtbaren Ausschnitt ein. **Fortsetzen** springt zu den neuesten Einträgen. **Trennen** schließt die GATT-Verbindung und lässt das Journal auslaufen.
5. Im Tab **DISCOVER** startet **DISCOVER senden** einen Suchlauf. Das Dropdown zeigt die Suchläufe mit Startzeit, Tag und Antwortzahl. Unter dem Dropdown stehen Status und Antworten des ausgewählten Laufs. Beim Senden wird der neue Lauf automatisch ausgewählt. Die App behält die letzten 20 Suchläufe der App-Sitzung über Verbindungswechsel hinweg.

BLEBeacons diente als Vorlage für Gradle, Activity, ViewModel, Berechtigungsabfrage, Scan-Callbacks und lokale Dateiaufzeichnung. GATT und Companion-Protokoll sind hier implementiert. TCP und der OpenStreetMap-Kartenpicker verwenden die Android-Internetberechtigung. Die App arbeitet ohne Cloud oder MQTT. App-Daten sind vom automatischen Android-Backup und Android-Gerätetransfer ausgeschlossen.

## Backup und Wiederherstellung

Im Tab **Verbindung → Backup und Wiederherstellung** lassen sich zwei Arten von `.pmbackup`-Dateien erstellen. Android öffnet die Dateiauswahl. Für jede Datei wird ein Passwort mit mindestens zwölf Zeichen benötigt. Die App verschlüsselt Inhalt und Schlüssel per AES-256-GCM und leitet den Dateischlüssel mit PBKDF2-HMAC-SHA-256 ab.

- **App-Daten sichern** enthält einen konsistenten SQLite-Snapshot aller lokalen Companion-Historien mit Chats, Lesestatus und RX-Rohdaten sowie die App-Einstellungen. Zum Wiederherstellen den Companion trennen, **Sicherung öffnen** wählen, das Passwort eingeben und das Ersetzen der lokalen Daten bestätigen.
- **Companion-Setup sichern** liest Gerätename, Funkparameter und Sendeleistung, Position, Advert- und Telemetrieparameter, unterstützte GPS-, Multi-ACK- und Pfadoptionen, Standard-Scope, Kanäle einschließlich Kanalschlüsseln und die vom Companion gelieferten Kontakte. Zum Wiederherstellen das Ziel über BLE oder TCP verbinden und die Sicherung öffnen. Gesicherte Kanal-Slots werden einschließlich leerer Slots übernommen. Weitere Slots und zusätzliche Zielkontakte bleiben erhalten. Vorhandene Kontakte werden anhand ihres vollständigen öffentlichen Schlüssels aktualisiert. Neue Kontakte werden in der Reihenfolge der Sicherung bis zur Kapazitätsgrenze übernommen. Die Abschlussmeldung nennt die Zahl der ausgelassenen Kontakte. Gerätespezifische Zugangsdaten wie WLAN-Passwort und BLE-PIN sind vom Setup-Export ausgenommen.
- **Privaten Identitätsschlüssel mitsichern** ist beim Export optional. Beim Restore gibt es eine eigene Auswahl zum Ersetzen der Zielidentität. Schlüsselimport und -export hängen vom Firmware-Build ab. MeshCore `26079dea` kann beide Befehle separat deaktivieren. Bei einer Ablehnung des Imports bleibt das übrige Setup bis zu einem erneuten Restore ohne Identitätswechsel unverändert. TCP überträgt Companion-Daten ohne Transportverschlüsselung.

Nach dem Setup-Restore wird der Companion getrennt. Beim Identitätsumzug den bisherigen Companion ausschalten und das Ersatzgerät neu verbinden. Wenn die Firmware eine Änderung mitten im Restore ablehnt oder die Verbindung abbricht, können vorherige Schritte bereits übernommen sein. PocketMonitor meldet den Abbruch und sendet keine ausstehenden Änderungen automatisch erneut.

Beim Setup-Restore zeigt der Dialog den Fortschritt für belegte Kanal-Slots und Kontakte sowie die Zahl der ausgelassenen Kontakte. Im Tab **Verbindung** startet **Companion neu starten** das verbundene Gerät nach Bestätigung neu.

## TCP-Verbindung

Im Tab **Verbindung** unter **TCP** die IP-Adresse des erreichbaren MeshCore-Wi-Fi-Companions eingeben. Den Firmware-Port verwenden, standardmäßig **5000**, und **Verbinden** wählen. IPv4 und IPv6 sind möglich. Die App speichert den zuletzt zum Verbinden verwendeten Endpunkt lokal. TCP funktioniert auch bei ausgeschaltetem Bluetooth.

**Automatisch wiederverbinden** ist anfangs ausgeschaltet. Der Schalter wirkt auf die laufende TCP-Sitzung und wird gespeichert. Nach einem unerwarteten Abbruch einer erfolgreich initialisierten Sitzung versucht der Hintergrunddienst bei eingeschaltetem Schalter, denselben Endpunkt nach 2, 4, 8, 16 und dann jeweils 30 Sekunden wieder zu erreichen. Vor der weiteren Initialisierung prüft die App den vollständigen öffentlichen Companion-Schlüssel aus `SELF_INFO`. **Trennen** im Tab oder in der Hintergrundbenachrichtigung beendet die Verbindung und alle geplanten Versuche. Die automatische Wiederverbindung gilt für die laufende Dienstsitzung.

Der MeshCore-Wi-Fi-Transport verwendet unverschlüsseltes TCP. Jedes Frame enthält den Richtungsmarker `0x3C` zum Companion bzw. `0x3E` zur App, die Payload-Länge als 16-Bit-Wert in Little Endian und den unveränderten Companion-Payload. Die Implementierung verwendet das Firmware-Limit von 176 Payload-Bytes. [MeshCore-Wi-Fi-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/wifi/SerialWifiInterface.cpp) und [Companion-Protokoll](https://github.com/meshcore-dev/MeshCore/blob/main/docs/companion_protocol.md).

## Packet Radio

Unter **Verbindung → Packet Radio** verbindet sich PocketMonitor per
BLE-KISS mit einem ZInkPacket-Funkgerät. Der AX.25-Monitor empfängt
UI-Frames und kann Text als UI-Frame senden. Im **AX.25-Verbindungsdialog**
steht eine Modulo-8-Verbindung für quittierten Text in beide Richtungen
bereit. Das optionale VIA-Feld enthält die Digipeater in Hinreihenfolge.
[Bedienung und Firmware-Vertrag](docs/packet-radio.md) · [Funkabnahme](docs/packet-radio-rf-acceptance.md#connected-mode-040)

## BLE-Transport

| Funktion | Umsetzung |
| --- | --- |
| GATT | Service `6E400001-B5A3-F393-E0A9-E50E24DCCA9E`, Write mit Bestätigung an `6E400002-…`, Notifications von `6E400003-…` via CCCD `0x2902`. |
| MTU | Fordert 512 an und zeigt die ausgehandelte MTU an. Ab 179 passen die 176 Bytes der referenzierten Firmware in eine ATT-Notification. Bei einer kleineren ausgehandelten MTU warnt die App vor möglichen Einschränkungen. |
| App Start | `01 00 00 00 00 00 00 00` gefolgt von UTF-8 `PocketMonitor`. Erwartet `SELF_INFO` (`0x05`). |
| Device Query | `16 03` nach bestätigtem App Start. Erwartet `DEVICE_INFO` (`0x0D`). |
| Kontaktliste | `04` nach abgeschlossener Initialisierung und bei manueller Aktualisierung. Ab BLE-MTU 151 passt ein Kontaktframe vollständig in eine Notification. |
| Passives RX | Speichert sämtliche TX-Notifications bytegetreu, auch Antworten, unbekannte Codes und Duplikate. `0x88` speist die Live-Funk-Ansicht. |
| DISCOVER | Ausschließlich per Button. Suchlauf und Detailabfragen nutzen die serielle BLE- oder TCP-Sitzung. |

Die Protokolldokumentation beschreibt den BLE-Transport und listet `0x88` als `PACKET_LOG_DATA`. Die Feldgrenzen stammen aus `logRxRaw`. Die Firmware sendet den Push bei aktiver Verbindung und nur, wenn er in die maximale Framegröße passt. [Companion-Dokumentation](https://docs.meshcore.io/companion_protocol/), [Companion-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/companion_radio/MyMesh.cpp), [Firmware-Transportheader](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/BaseSerialInterface.h)

## Kontaktliste und Hop-Auflösung

`CMD_GET_CONTACTS` (`0x04`) wird ohne optionalen `since`-Zeitstempel gesendet. Die Referenzfirmware antwortet mit `CONTACTS_START` (`0x02`, 32-Bit-Gesamtzahl), je einem `CONTACT`-Frame (`0x03`) und `END_OF_CONTACTS` (`0x04`, jüngstes Änderungsdatum). Jeder 148-Byte-Kontaktframe enthält den 32-Byte-Public-Key, Typ, Flags, kodierte Ausgangspfadlänge (`0xFF` bei unbekanntem Pfad), 64 Bytes Ausgangspfad, 32 Bytes für den nullterminierten Anzeigenamen, Advert-Zeit, vorzeichenbehaftete Koordinaten in Millionstel Grad und Änderungszeit. Die 32-Bit-Felder sind Little Endian. Gerätetypen werden vollständig übernommen, einschließlich unbekannter Typcodes. [Companion-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/companion_radio/MyMesh.cpp), [ContactInfo](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/ContactInfo.h), [Gerätetypen](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/AdvertDataHelpers.h)

Die App sammelt die Liste auf dem GATT-Thread und übernimmt sie nach Schreibbestätigung, gültigem Endframe und passender Anzahl unterschiedlicher Schlüssel. Asynchrone Pushes wie Funk-RX oder neue Adverts laufen parallel ins Journal. Der Cache zeigt den letzten vollständigen Abruf der laufenden Sitzung. Änderungen auf dem Companion werden beim nächsten Abruf sichtbar. Ein fehlerhafter Abruf lässt den letzten vollständigen Bestand verfügbar. Nach zehn Sekunden ohne Fortschritt oder bei fehlgeschlagener GATT-Schreibbestätigung ist eine neue Verbindung für die nächste Abfrage nötig. Das Protokoll hat keine Anfrage-ID, mit der verspätete Antworten einer neuen Abfrage zugeordnet werden könnten. Passiver RX läuft dabei weiter.

Der Abruf umfasst die gespeicherten Kontakte, die der Firmware-Iterator ausgibt. Die Referenz überspringt reservierte temporäre Anonymkontakte und gibt Einträge mit `lastmod = 0` selbst ohne `since`-Argument nicht aus. Änderungen während des Iterierens können zu einer abweichenden Anzahl führen. In diesem Fall meldet die App die Liste als unvollständig. Beim Trennen wird der Cache verworfen. Eine pausierte Anzeige aus einer früheren Verbindung bleibt an ihr ursprüngliches Journal gebunden. [Firmware-Iterator](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/BaseChatMesh.cpp), [Companion-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/companion_radio/MyMesh.cpp)

Der Resolver vergleicht die tatsächlichen Hop-Bytes mit den jeweils ersten Bytes der Public Keys von geladenen Repeatern. Normale Funkpfade verwenden 1, 2 oder 3 Bytes pro Hop. Der Vierbyte-Modus ist dort reserviert. TRACE verwendet für die geplanten Hops 1, 2, 4 oder 8 Bytes gemäß den Flags und führt die gemessenen SNR-Werte separat. Ein Treffer ist nur innerhalb des geladenen Repeater-Bestands eindeutig. Unbekannte Hops bleiben in Hex sichtbar, Kollisionen erscheinen als Präfix mit Trefferzahl und in den Details mit den Kandidaten. RSSI, SNR und Positionsdaten fließen nicht in die Zuordnung ein. [Packet.cpp](https://github.com/meshcore-dev/MeshCore/blob/main/src/Packet.cpp), [TRACE-Verarbeitung](https://github.com/meshcore-dev/MeshCore/blob/main/src/Mesh.cpp), [Schlüsselabgleich](https://github.com/meshcore-dev/MeshCore/blob/main/src/Identity.h)

Der Präfixindex entsteht einmal pro vollständigem Abruf. Sichtbare Paketzeilen und offene Details lösen ihre vorhandenen Pfade mit dem aktuellen Index auf, auch bei pausierter Liste. Die Live-Ansicht kürzt lange Namen und bricht lange Pfade über mehrere Zeilen um. Pfadbytes, Paketdecoder, Journalformat und bestehender Anzeigetakt bleiben erhalten.

## Paketdecoder

| Bereich | Dekodierte Felder |
| --- | --- |
| Companion-Push `0x88` | Byte 0 Eventcode, Byte 1 SNR als vorzeichenbehaftetes Byte geteilt durch 4, Byte 2 RSSI als vorzeichenbehaftetes Byte in dBm. Ab Byte 3 beginnt das Funkpaket. Das Event enthält weder eine eigene Längenangabe noch einen Zeitstempel. Die App zählt die gelieferten Funkbytes und erfasst den Zeitpunkt des Android-GATT-Callbacks. |
| MeshCore v1 | Headerbyte mit Version, Typ und Routingmodus, optionale zwei 16-Bit-Transportcodes, Pfadlängenbyte, Hop-Präfixe und Payload-Länge. Normale Pfade tragen Präfixe mit 1, 2 oder 3 Bytes. |
| ADVERT | Öffentlicher Schlüssel, Advert-Zeit, Signaturbytes und optionale Appdaten mit Name und Position. Die App verifiziert die Signatur nicht. |
| Verschlüsselte Pakete | Sichtbare Absender- und Empfängerpräfixe, Senderschlüssel bei ANON_REQ oder Kanal-Hash bei GRP_TXT und GRP_DATA. MAC und Länge des Ciphertexts sind sichtbar. |
| ACK und Multipart-ACK | Vierbyte-Kennung und bei der Sechsbyte-Variante Versuchs- und Zufallsbyte. Bei MULTIPART auch Untertyp und Zahl der verbleibenden Teile. |
| TRACE | Tag, Auth-Code und Flags, geplanter Pfad mit eigenen Präfixbreiten und bereits gemessene SNR-Werte aus dem Header-Pfadbereich. |
| CONTROL / DISCOVER | Untertyp und Flags. Bei DISCOVER_REQ außerdem Tag, Typfilter, Präfixmodus und optionales `since`. Bei DISCOVER_RESP Tag, Knotentyp, SNR der Anfrage am antwortenden Knoten sowie 8-Byte-Präfix oder vollständiger 32-Byte-Schlüssel. |
| Vergleichskennung | Erste 8 Bytes von SHA-256 über Pakettyp und Payload wie in `Packet::calculatePacketHash`. Bei TRACE fließt zusätzlich das Pfadlängenfeld als 16-Bit-LE-Wert ein. Die Kennung dient dem Vergleich und die App zeigt Wiederholungen weiterhin einzeln an. |

Der Decoder folgt dem offiziellen Paket- und Payload-Format. Die Implementierung von TRACE, verlängerten ACKs und Vergleichshash stützt sich zusätzlich auf den Firmwarecode. [Paketformat](https://docs.meshcore.io/packet_format/), [Payload-Referenz](https://docs.meshcore.io/payloads/), [Mesh.cpp](https://github.com/meshcore-dev/MeshCore/blob/main/src/Mesh.cpp), [BaseChatMesh.cpp](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/BaseChatMesh.cpp), [Packet.cpp](https://github.com/meshcore-dev/MeshCore/blob/main/src/Packet.cpp)

Bei Flood-Paketen zeigt die App die bereits aufgezeichneten Hops. Bei Direct-Paketen zeigt sie den noch vorhandenen Pfad. Bei unbekannten Versionen, Typen und beschädigten Frames bleiben Rohdaten und die sicher erkennbaren Felder zugänglich. Da `0x88` kein Längenfeld enthält, lässt sich eine Kürzung nur erkennen, wenn dadurch eine bekannte Struktur verletzt wird.

### Kanäle

- Unter **Nachrichten** zeigt **Kanäle** die zuletzt gelesenen Slots sowie archivierte Kanäle mit Nachrichten. **Privat** zeigt private Unterhaltungen und **Roomserver** die verfügbaren Room-Kontakte und Verläufe pro Companion. Gespeicherte Nachrichten lassen sich offline lesen.
- In **Privat** und **Roomserver** stehen innerhalb der ungelesenen und der gelesenen Unterhaltungen die Favoriten zuerst. Die App verwendet dafür die geladene Kontaktliste des gewählten Companions. Innerhalb der Gruppen gilt die Sortierung „A–Z“ oder „Letzter Eingang“. Favoriten lassen sich unter **Kontakte** setzen.
- Beim Verbinden und nach einem Wartehinweis ruft PocketMonitor die Nachrichtenwarteschlange des Companion ab. Der Abruf entfernt die Einträge auf dem Companion. Die lokale Historie bewahrt Abholungen 30 Tage auf. Unter „Verbindung → Funkaufbewahrung“ lässt sich die Frist für Funkempfänge auf 1 bis 30 Tage einstellen. [Protokoll, Grenzen und Dublettenabgleich](docs/message-sync.md)
- Die Slots werden beim Verbindungsaufbau und bei geöffnetem Kanal-Tab regelmäßig gelesen, sobald der Companion-Befehlskanal frei ist. In einem aktiven Kanal lässt sich Text über den Companion senden. Der [Projektstand](PROJECT_STATUS.md#implementiert) beschreibt Scope-Auswahl, Sendestatus und lokale Repeat-Beobachtung.

### Öffentlicher Kanaltext und Scopes

- **Live-Funk** zeigt für entschlüsselte `GRP_TXT` den Kanal, den im Text angegebenen Absender und die Nachricht. Die Details enthalten auch den Nachrichtenzeitstempel und die Kanal-MAC. Der Absendername ist eine Angabe des Senders und kann von jedem mit Kanalschlüssel gesetzt werden.
- Im **Kanalchat** steht der Scope neben der Empfangszahl, etwa „2 Empfänge · Scope #de-ni“. PocketMonitor wertet dafür den ersten noch gespeicherten Funkframe der Nachricht aus. Unbekannte Codes und mehrdeutige Treffer sind gekennzeichnet. „Ohne Scope“ bezeichnet einen Empfang ohne Scope. Bei reinem Warteschlangenabruf oder nach Ablauf der Funkaufbewahrung fehlt die Angabe.
- `Public` funktioniert mit dem bekannten Standardschlüssel unabhängig von der Slotbelegung. Nach der Initialisierung liest PocketMonitor die in `DEVICE_INFO` gemeldeten Slots einzeln mit `GET_CHANNEL` (`0x1F`, BLE-MTU ≥ 53). Ein belegter Hashtag-Slot wird für die öffentliche Entschlüsselung übernommen, wenn seine 16 Schlüsselbytes den ersten 16 Bytes von SHA-256 über den UTF-8-Namen einschließlich `#` entsprechen. Im Live-Funk bleiben Privatkanäle als verschlüsselte Pakete sichtbar. Der Kanal-Hash ist das erste Byte von SHA-256 über den Schlüssel. Bei Hash-Kollisionen prüft der Decoder die zweibytegekürzte HMAC-SHA256 über den Ciphertext mit den passenden öffentlichen Schlüsseln. AES-128-ECB liefert Unix-Zeit (32 Bit LE), Text-Flags und den gegebenenfalls nullaufgefüllten UTF-8-Text. [Companion-Protokoll](https://docs.meshcore.io/companion_protocol/), [Firmware-Kryptografie](https://github.com/meshcore-dev/MeshCore/blob/main/src/Utils.cpp)
- Bei Transport-Routen prüft die App den ersten Transportcode gegen bekannte öffentliche Regionsnamen und den über `GET_DEFAULT_FLOOD_SCOPE` (`0x40`, Protokollversion ≥ 10, BLE-MTU ≥ 51) gelieferten Companion-Scope. Der 16-Bit-Code ist paketabhängig. Er stammt aus HMAC-SHA256 über Pakettyp und Funk-Payload mit dem Scope-Schlüssel. Mehrere Treffer werden als mehrdeutig angezeigt. Für unbekannte Scopes bleiben der Hexcode und in den Details auch der zweite Transportcode sichtbar. `0x0000` steht für den Wildcard-Scope. [TransportKeyStore.cpp](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/TransportKeyStore.cpp), [RegionMap.cpp](https://github.com/meshcore-dev/MeshCore/blob/main/src/helpers/RegionMap.cpp)

### Roomserver

Unter **Nachrichten → Roomserver** einen Room-Kontakt auswählen und **Anmelden** antippen. Das Passwort kann bei einem schon eingerichteten Berechtigungseintrag leer bleiben. Die App zeigt den vom Server bestätigten Lese- oder Schreibzugriff an. Die Anmeldung gilt für die aktuelle Companion-Sitzung. Das Passwort lässt sich [auf diesem Gerät speichern](#gespeicherte-server-passwörter).

Der Roomserver schickt verfügbare Beiträge, die PocketMonitor über die Companion-Warteschlange abholt. Empfangene Beiträge zeigen das vom Server übermittelte Absenderpräfix. Mit Schreibberechtigung sind Beiträge bis 150 UTF-8-Bytes und innerhalb der Transportgrenze möglich. Routingoptionen und Sendeversuche entsprechen Privatnachrichten. „Vom Roomserver bestätigt“ erscheint nach dem passenden Funk-ACK.

### Private Nachrichten und Repeater live

**Nachrichten → Privat** unterstützt ausgehende Nachrichten mit ACK-Status und konfigurierbaren Wiederholungen.
**Live-Funk → Repeater** zeigt lokal zugeordnete Repeater-Empfänge der letzten 30 Sekunden.
[Companion-Routing, Zuordnungsregeln und Funkprüfungen](docs/private-send-live-repeaters.md)

In **Live-Funk** und **Letzte 30 Sekunden** ergänzen die Balken den SNR-Wert in dB. In **DISCOVER** hat jeder gefundene Repeater zwei getrennte Anzeigen für RX (Antwort am Companion) und TX (Anfrage am Repeater). Beide zeigen den dB-Wert und die zugehörigen Balken. Fehlt der Messwert, bleiben die Balken ausgeblendet.

| SNR | Anzeige |
|---|---|
| Bis einschließlich −3 dB | Ein roter Balken |
| Über −3 bis einschließlich 0 dB | Zwei orange Balken |
| Über 0 dB | Drei grüne Balken |

## DISCOVER

- PocketMonitor sendet `37 80 04 <Tag in Little Endian>`. `0x37` ist `CMD_SEND_CONTROL_DATA`. `0x80` fordert vollständige Schlüssel an und `0x04` filtert auf Repeater. Das optionale `since`-Feld fehlt, also gilt der Firmware-Standardwert 0. Die Referenzfirmware sendet die Anfrage und die Antworten als Direct-Pakete mit leerem Pfad. [Companion-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/companion_radio/MyMesh.cpp), [Repeater-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/simple_repeater/MyMesh.cpp), [Payload-Referenz](https://docs.meshcore.io/payloads/)
- Senden erfordert eine initialisierte BLE- oder TCP-Verbindung, Companion-Protokollversion ≥ 8 aus `DEVICE_INFO`, bei BLE eine MTU ≥ 46 für das vollständige Standard-Antwortpaket und einen freien Companion-Befehlskanal. Die App wartet auf Transport-Schreibabschluss und `OK` (`00`). `OK` bestätigt die Annahme zum Senden durch die Firmware. Das Protokoll meldet dafür keinen Zeitpunkt der tatsächlichen LoRa-Aussendung. `ERR` (`01 <Code>`) und `DISABLED` (`0F`) erscheinen als Fehlschlag. Nach fünf Sekunden ohne vollständige Bestätigung oder bei unklarem Befehlsstatus muss man für weitere Companion-Befehle neu verbinden, weil die Befehlsantworten keine Anfrage-ID tragen. Passiver RX läuft weiter. [Companion-Dokumentation](https://docs.meshcore.io/companion_protocol/), [Companion-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/companion_radio/MyMesh.cpp)
- Während des Suchlaufs und mindestens zwei Sekunden ab Tastendruck bleibt der Button gesperrt. Nach Bestätigung läuft ein acht Sekunden langes Antwortfenster. Ein Verbindungsabbruch beendet einen aktiven Lauf und behält bereits bestätigte Ergebnisse. Die App sendet ausschließlich durch einen erneuten Tastendruck. Repeater können Discovery verbergen oder Antworten durch ein Firmware-Limit unterdrücken. [Repeater-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/simple_repeater/MyMesh.cpp)
- Nur gültige Zero-Hop-Repeater-Antworten aus `0x88` mit passendem 32-Bit-Tag derselben Companion-Sitzung werden zugeordnet. Der zusätzliche Control-Push `0x8E` bleibt in den Rohdaten. Ein Treffer vor der Bestätigung wird gepuffert und erst nach `OK` angezeigt. Spätere Treffer derselben Verbindung bleiben bei einem noch vorhandenen ursprünglichen Lauf und sind nach Ende des Fensters als verspätet markiert. Unzuordenbare Funkantworten bleiben in **Live-Funk** sichtbar. Der Tag korreliert die Antwort, die angegebene Repeater-Identität ist ungeprüft. [Payload-Referenz](https://docs.meshcore.io/payloads/), [Companion-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/companion_radio/MyMesh.cpp)
- Pro Lauf zeigt DISCOVER die ersten 256 Antworten in Empfangsreihenfolge mit ihren Messwerten. Weitere Antworten werden gezählt. Die Begrenzung betrifft nur die DISCOVER-Ansicht. Das RX-Journal behält die Rohframes gemäß der eingestellten Aufbewahrungsfrist. Wiederholungen sind als Duplikat gekennzeichnet. Der Kontaktcache löst vollständige Schlüssel exakt und 8-Byte-Präfixe innerhalb der bekannten Repeater auf. Unbekannte Schlüssel erscheinen als Präfix, Präfixkollisionen als mehrdeutig. Ein späterer vollständiger Kontaktabruf aktualisiert die Namensauflösung für die Läufe derselben Verbindung.
- **RX** ist das Antwort-SNR am Companion. **TX** ist das vom Repeater gemeldete SNR der Anfrage. Das RSSI stammt aus dem lokalen Empfang derselben Antwort. Die Empfangszeit stammt aus dem Android-GATT-Callback. Die Antwortlatenz ist die monotone Zeit vom Suchlaufstart unmittelbar vor dem BLE-Write bis zum Callback und umfasst BLE, Firmware-Wartezeit und die zufällige Antwortverzögerung des Repeaters. [Repeater-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/simple_repeater/MyMesh.cpp), [Payload-Referenz](https://docs.meshcore.io/payloads/)

### Repeater abrufen und speichern

**Bekannter Repeater:** Öffne unter **Kontakte → Repeater** den gewünschten Eintrag. Du kannst Name und Eigentümerinfo oder die Regionen direkt im Dialog abrufen, ohne Suchlauf oder Anmeldung. Die Antworten bleiben im geöffneten Dialog. Der gespeicherte Name bleibt unverändert. Der Repeater muss ohne Zwischenstation erreichbar sein.

**DISCOVER:** Tippe auf einen Treffer und warte das Antwortfenster ab. Für beide Einstiege brauchst du denselben Companion, den vollständigen öffentlichen Schlüssel des Repeaters und Companion-Protokoll 13 oder höher. Bei BLE muss die MTU mindestens 151 betragen. Unter 179 verwirft die App Antworten genau am Nutzdatenlimit, weil sie abgeschnitten sein könnten.

- **Name und Eigentümerinfo abrufen** sendet eine gemeinsame ANON REQ. Bei leerer Eigentümerinfo bleibt der Name sichtbar. Bei DISCOVER übernimmt die App ihn als Vorschlag ins noch unbearbeitete Namensfeld.
- **Regionen (Scopes) abrufen** sendet eine eigene Anfrage. Der Repeater meldet die für Flood freigegebenen Regionen, soweit sie in die Antwort passen.
- Nur bei DISCOVER verfügbar. **Als Repeater speichern** schreibt den Kontakt erst auf Tastendruck mit direktem Pfad ohne Zwischenstation. Ohne abgerufenen Namen dienen die ersten acht Hex-Zeichen als editierbarer Vorschlag. Bei bereits gespeichertem Schlüssel bleibt die Schaltfläche deaktiviert.

**Kontaktpfad.** Für eine Abfrage stellt die App einen vorhandenen Flood- oder Mehrhop-Pfad vorübergehend auf Zero Hop. Nach der Antwort oder einem Funk-Timeout prüft sie die Wiederherstellung. Bei einem Verbindungsabbruch kann der direkte Pfad bestehen bleiben. Verbinde denselben Companion und rufe denselben Repeater erneut ab. Bei offener Pfadsicherung prüft die App zuerst die Wiederherstellung. Tippe danach für die Funkanfrage noch einmal.

**Speicherergebnis.** Die App prüft nach dem Firmware-OK den einzelnen Kontakt und die vollständige Kontaktliste. Bei manchen Firmwareständen belegt ein unbekannter Repeater nach einer ANON REQ einen reservierten Platz. Wenn nur die Schlüsselabfrage gelingt, ist die Aufnahme ins reguläre Kontaktbuch unbestätigt. Der reservierte Platz kann dabei belegt bleiben.

## Repeater-Fernverwaltung

Unter **Nachrichten → Repeater-Administration** neben **Roomserver** den Repeater öffnen. Die Liste zeigt Favoriten zuerst und sortiert beide Gruppen alphabetisch. Repeater lassen sich anhand des Namens oder des öffentlichen Schlüssels suchen. Favoriten werden im Kontakte-Tab gepflegt.

In der Repeater-Ansicht „Anmelden“ wählen und die Anmeldung senden. Bei einem vorhandenen Berechtigungseintrag kann das Passwortfeld leer bleiben. PocketMonitor zeigt die vom Repeater bestätigte Rolle an. „Status abfragen“ lädt die Statuswerte und zeigt den Empfangszeitpunkt. Für die Statusantwort benötigt BLE eine ATT-MTU von mindestens 82. Die Funktion ist auch über MeshCore-TCP verfügbar.

Unter **Routing** gilt die Auswahl für Anmeldung, Status und Nachbarseiten des gewählten Repeaters. **AUTO** verwendet den Pfad des Companions. **MANUELL** konfiguriert einen Direct-Pfad aus geordneten 1-, 2- oder 3-Byte-Hop-Präfixen. PocketMonitor schreibt und prüft den Kontaktpfad vor dem Funkbefehl. Mehrbyte-Pfade benötigen Companion-Protokollversion 10. Das Lesen und Schreiben des vollständigen Kontaktframes benötigt über BLE eine ATT-MTU von mindestens 151.

Direct und Flood lassen sich getrennt auf 0–4 zusätzliche Versuche einstellen. Standard sind 0 Retries und ausgeschalteter Flood-Fallback. Der optionale Fallback setzt nach dem letzten Direct-Timeout den Kontaktpfad am Companion zurück. Beginnt AUTO bereits über Flood, gilt sofort das Flood-Budget. Bei aktiven Retries oder Fallback prüft PocketMonitor den Kontaktpfad vor jedem Versuch. Dafür benötigt BLE ebenfalls eine ATT-MTU von mindestens 151. Nach Rückkehr zu AUTO setzt PocketMonitor beim nächsten Abruf einen noch vorhandenen, von der App gesetzten manuellen Pfad zurück.

Retries starten nach Ablauf des Funk-Antwortfensters. Der Repeater kann ein falsches Passwort ohne Antwort verwerfen. Die Firmware liefert bei Login und Status keinen Request-Tag. Eine verspätete Antwort desselben Ziels kann deshalb im nächsten Antwortfenster dem aktuellen Versuch zugeordnet werden. Bei fehlender serieller Bestätigung ist eine Neuverbindung nötig.

Mit „Nachbarn abfragen“ zeigt PocketMonitor die vom Repeater gemeldeten Nachbarn in einer Tabelle, zuletzt gehörte zuerst. Die Spalten zeigen den Nachbarn mit Acht-Byte-Schlüsselpräfix und gegebenenfalls aufgelöstem Kontaktnamen, das Alter beim Abruf und den SNR in dB mit denselben Balken wie im Live-Funk. „Weiter“ und „Zurück“ laden jeweils eine Seite. Jede Seite ist ein neuer Funkabruf. Wenn sich die Nachbarliste dazwischen ändert, können sich Einträge zwischen den Seiten verschieben. Über BLE ist mindestens ATT-MTU 47 nötig.

### Repeater-CLI

Nach bestätigter Anmeldung als **Admin** öffnet „Repeater-CLI“ das Vollbildterminal des gewählten Repeaters. Wie im Companion-Terminal sind Antworten auswählbar und ältere Befehle mit ↑ und ↓ abrufbar und editierbar. Der Verlauf gehört zum jeweiligen Repeater in der aktuellen Companion-Sitzung. „Leeren“ leert die Ausgabe und erhält den Befehlsverlauf.

In beiden Terminals fordert PocketMonitor die Android-Tastatur auf, Befehle ohne Autokorrektur und Wortvorschläge einzugeben. Ob die Tastatur das berücksichtigt, hängt von der Tastatur-App ab. Die Texteingabe in Chats bleibt unverändert.

Jedes Senden führt einen einzelnen Funkversuch über den gewählten AUTO- oder Direct-Pfad aus. Bleibt die Antwort aus, kann der Repeater den Befehl trotzdem ausgeführt haben. Die Ausgabe kommt über die Companion-Nachrichtenwarteschlange. Der Abruf benötigt BLE-MTU 176 oder TCP. Bei langen Antworten kann BLE-MTU 179 erforderlich sein. Klartextbefehle und -antworten der CLI bleiben im flüchtigen Terminalverlauf.

### Gespeicherte Server-Passwörter

Im Anmeldedialog für Repeater und Roomserver speichert die Option „Passwort auf diesem Gerät speichern“ das Passwort nach der bestätigten Anmeldung. Beim nächsten Öffnen ist es verdeckt vorausgefüllt. „Gespeichertes Passwort löschen“ entfernt den Eintrag im selben Dialog. Der Eintrag ist an die vollständigen öffentlichen Schlüssel des Companions und des Zielkontakts sowie an den Zieltyp gebunden. Die App verwendet AES-GCM mit einem Schlüssel im Android Keystore. App- und Companion-Sicherungen sowie Android-Backup und Gerätetransfer enthalten diese Einträge nicht.

## HF-Diagnose

Unter **Verbindung** erscheint **HF-Diagnose** neben der Companion-CLI, sobald mindestens eine gültige Antwort vorliegt. Ab Companion-Protokoll 14 prüft die App in dieser Ansicht pro Verbindung einzeln `get lbt.stats`, `get cad.stats` und `get cad.ceiling`. Der Firmware-Name spielt keine Rolle. Der Abruf erfolgt lokal über BLE oder TCP und lässt Funkparameter und Zähler unverändert.

Öffnen aktualisiert die Werte. **Aktualisieren** startet einen neuen Abruf. **Auto · 60 s** läuft nur bei geöffneter Diagnose im Vordergrund. Der Nachrichtenabruf hat Vorrang. Die Uhrzeit zeigt den letzten erfolgreichen Teilabruf. Bei einem Fehler oder nach zwei Minuten markiert die App betroffene Werte als veraltet. Bleibt die serielle Antwort aus, greift die bestehende Befehlssperre bis zur Neuverbindung.

- **Listen Before Talk** zeigt, wie oft CAD vor einem Sendeversuch einen belegten Kanal meldete. Der Anteil ist `busy / (clr + busy)`. Er misst keine zeitliche Kanalauslastung und bestätigt keine Aussendung.
- **Adaptive CAD** hebt den aktuellen Arbeitspunkt hervor. Die Balken zeigen Fehlalarme pro Probe (`f / p`). Ohne Versuche steht ein Strich anstelle einer Quote. Bei kurzen oder abgeschnittenen Antworten können einzelne Werte oder Arbeitspunkte fehlen.
- **RSSI-Sampler** zeigt die mittlere Streuung und den Anteil der Bursts ohne Streuung. Zusätzliche Zähler ohne belegte Bedeutung behalten ihre Firmware-Kürzel.

Die Ansicht hält nur die letzten Live-Werte der aktuellen Verbindung im Speicher.

## Akku und Noise Floor

PocketMonitor liest nach der Initialisierung und dann etwa alle 30 Sekunden die Akkuspannung des verbundenen Companions (`GET_BATT_AND_STORAGE`, Millivolt → Volt) und ab Companion-Protokollversion 8 den Noise Floor (`GET_STATS`, Radio-Untertyp, dBm). Die Abfrage wartet, solange eine Kontaktabfrage oder DISCOVER läuft. Ein Strich steht für einen noch fehlenden oder nicht verfügbaren Messwert. [Companion-Firmware](https://github.com/meshcore-dev/MeshCore/blob/main/examples/companion_radio/MyMesh.cpp)

## RX-Journal

**Historie** öffnet bei getrennter Verbindung die gespeicherten Daten eines bekannten Companion. **Live-Funk**, **Rohdaten** und **Kanäle** zeigen gespeicherte und neu eingehende Daten aus derselben lokalen SQLite-Datenbank. Über **Ältere** und **Neuere** lässt sich der Verlauf seitenweise durchsuchen. Bei einer neuen Verbindung wählt die App nach der Identifikation automatisch den verbundenen Companion aus.

[Companion-Historie, Datenmodell und Aufbewahrung](docs/companion-history.md)

## Verifikation

- Sprint 3 wurde offline mit JDK 21, Android SDK 36 und Gradle 8.13 geprüft. `assembleDebug`, `testDebugUnitTest` (37 Tests) und `lintDebug` waren erfolgreich. Lint meldet keine Befunde. Die zwölf neuen Tests prüfen Befehlscodierung, OK und Fehlerframes, Zuordnung, SNR-Richtungen, Schlüsselauflösung, mehrere Antworten, Duplikate, verspätete Antworten, Abbruch, Sendesperre und die unveränderten RX-Rohdaten.
- Auf dem Moto G77 lief ein BLE-Praxistest mit einem lokalen BlueZ-Testdienst bei MTU 498. Vier Tastendrücke ergaben genau vier DISCOVER-Writes mit verschiedenen Tags. Geprüft wurden erfolgreiche Annahme, Antwortanzeige, Button-Sperre, Firmware-Ablehnung, verspätete Antwort, Timeout, Erhalt der Live-Pause beim Tabwechsel und Abbruch nach einer bestätigten Antwort. Beide RX-Journale enthielten zusammen alle 27 Notifications bytegleich in Empfangsreihenfolge. Die Testdaten stammten vom BLE-Testdienst. Der LoRa-Praxistest mit echter Companion-Firmware steht aus.
- Sprint 2.2 wurde offline mit JDK 21, Android SDK 36 und Gradle 8.13 geprüft. `assembleDebug`, `testDebugUnitTest` (25 Tests) und `lintDebug` waren erfolgreich. Lint meldet keine Probleme.
- Neun neue Unit-Tests prüfen unter anderem eine 300 Einträge lange Kontaktliste, leere und fehlerhafte Listen, Gerätetypen und Metadaten, eingestreute Pushes, Antworten vor der Schreibbestätigung, reguläre und TRACE-Präfixbreiten, Kollisionen, Aktualisierungen und Verbindungswechsel. Die rückwirkende Auflösung verwendet denselben bereits dekodierten Paketpfad. Die BLE-Prüfungen für Sprint 2.2 verwenden synthetische Frames.
- Die Tests prüfen Companion-Feldgrenzen, vorzeichenbehaftete Signalwerte, verschlüsselte und unbekannte Typen, Pfadvarianten, DISCOVER, beschädigte Frames und die bytegetreue Erhaltung der Daten. Der Journaltest prüft die Reihenfolge und alle Bytes von 5.000 synthetischen Notifications.
- Drei echte Funkpakete (GRP_TXT, erweitertes ACK und TRACE) stammen aus einem lokalen MeshCore-OnAir-RX-Archiv. Die Fixtures enthalten nur die originalen Funkbytes ohne Observer-Metadaten. Die Tests für das Companion-Format verwenden synthetische Notifications. Die verfügbaren Companion-Aufzeichnungen aus Sprint 1 stammen vom BlueZ-Testdienst.
- Im vorigen Sprint wurden auf dem Moto G77 mit lokalem BlueZ-GATT-Testdienst und MTU 498 die Live-Liste, Paketdetails, Rohdatenansicht, Wischgeste und Pause/Fortsetzen geprüft. Während der Pause gingen 560 weitere Notifications ein. Nach dem Fortsetzen zeigte die Liste die jüngsten 500 Funkereignisse. Das Journal enthielt 581 von 581 Notifications bytegleich in Sendereihenfolge. Der Hardwaretest verwendete BLE-Wiedergabe mit synthetischen Events und archivierten Funkbytes.
- Bei aktiver Nachführung wurden 560 weitere Notifications mit rund 42 pro Sekunde eingespielt. Die Ansicht erreichte den neuesten Eintrag. Androids `gfxinfo` markierte 63 von 252 gerenderten Frames als verspätet. Die Darstellung kann bei dieser Last sichtbar ruckeln.
