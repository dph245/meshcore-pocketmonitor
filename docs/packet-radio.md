# Packet Radio in PocketMonitor

Unter **Verbindung → Packet Radio** nach BLE-Geräten suchen, den Heltec mit
ZInkPacket und BLE-KISS wählen und verbinden. Falls Android einen BLE-PIN
abfragt, die Kopplung mit dem PIN der Firmware bestätigen. Das eigene
Rufzeichen und SSID über „Eigenes Rufzeichen“ setzen. Beim Ziel können
Rufzeichen und SSID gemeinsam eingegeben werden, zum Beispiel `N0CALL-7`.
Ein Druck auf „UI-Frame senden“ übergibt den Text als AX.25-UI-Frame an den
KISS-Port. Ohne Digipeater passen 166 UTF-8-Bytes in das Textfeld.

Der Monitor zeigt Quelle, Ziel, gegebenenfalls Digipeater mit H-Bit (`*`),
PID und Nutzdaten. Binärdaten erscheinen in Hex. Andere empfangene
Datenframes bleiben als Hex sichtbar. Die Anzeige hält die jüngsten 200
Frames im Speicher. Beim Schließen der Ansicht endet die KISS-Sitzung,
das eigene Rufzeichen bleibt in privaten App-Einstellungen gespeichert.
„TX · BLE bestätigt“ bezeichnet den Abschluss aller ATT Write Requests.
KISS liefert hier keine Bestätigung der Funkwarteschlange, Aussendung
oder Zustellung. Nach einem Schreibfehler bleibt der Text im Editor.

## AX.25-Verbindungsdialog

Nach Aufbau der KISS-Verbindung unter „AX.25-Verbindungsdialog“ das
Zielrufzeichen mit optionaler SSID eingeben. Ein direkter Link hat ein
leeres VIA-Feld. Für einen Digipeater-Pfad die Rufzeichen in
Hinreihenfolge durch Kommas trennen. „Eingehende Verbindungen erlauben“
schaltet die Annahme eines adressierten Verbindungsaufbaus ein, solange
der Dialog offen ist.

Eine aktive Verbindung kann Text in beide Richtungen übertragen. Ein
ausgehender Text wartet auf die AX.25-Quittung der Gegenstation. Der
Dialog zeigt an, wenn deren Empfang vorübergehend blockiert ist (RNR).
Das UTF-8-Limit beträgt 166 Byte abzüglich 7 Byte je VIA-Adresse. Der
Dialog hält die jüngsten 100 Nachrichten im Arbeitsspeicher. Ein neuer
Link beginnt mit einem leeren Dialogverlauf.

„AX.25 trennen“ lässt einen ausstehenden Textversuch auslaufen und
sendet DISC. Die KISS-Verbindung bleibt für UI-Frames und neue Links
verfügbar. Der Link endet bei Verlust der BLE-Sitzung. Abgebrochene
Übertragungen werden entsprechend angezeigt und nach einer neuen
KISS-Verbindung nicht fortgesetzt.

Die App nutzt Modulo 8 mit MAXFRAME 1, PID `F0`, T1 von 10 Sekunden
und N2 von 2. Die Überwachung beginnt nach abgeschlossener BLE-Übergabe
des jeweiligen Kommandos. Bei ausbleibender Datenquittung fragt die App
mit RR/P den Empfangsstand ab. Die Gegenstation steuert mit RR, RNR und
REJ die Fortsetzung. Eine fertige BLE-Übergabe und eine AX.25-Quittung
werden getrennt angezeigt. Als Protokollreferenz dient ZInkPacket
`df146cc` mit `zephcore/lib/ax25/ax25.c` für das Drahtformat und
`zephcore/app/Ax25Link.cpp` für Sequenzprüfung, Rückpfad und T1/N2.

## Codebasis und Firmware-Vertrag

Die vorhandene Android-App liefert Compose, Berechtigungsablauf, den
NUS-gefilterten BLE-Scan und die API-kompatiblen GATT-Schreibfunktionen.
Das Paket `packet` besitzt eine eigene Activity, GATT-Sitzung und einen
eigenen Monitor. Companion-Protokoll, dessen Foreground-Service und die
MeshCore-Historie verwenden weiterhin ihre bisherigen Datenpfade. Der
zulässige gleichzeitige Betrieb beider Ansichten am selben Funkgerät
gehört zur offenen Geräteabnahme.

Referenz ist [ZInkPacket `df146cc`](https://github.com/dph245/zinkpacket/blob/df146ccd68ef1217e88d526416120e365ae87635/docs/ZINKPACKET_SPRINT_7.md)
mit den Quellen `zephcore/adapters/ble/BleAx25Kiss.cpp`,
`zephcore/adapters/ble/ZephyrBLE.cpp`, `zephcore/app/Ax25Kiss.cpp` und
`zephcore/lib/ax25/ax25.c`. Die Firmware kündigt NUS an und stellt
KISS als eigenen GATT-Dienst bereit. Die App prüft Dienst, Eigenschaften
und CCC nach dem Verbinden und benutzt den geschützten CCC wie der
vorhandene Companion-Pfad. Ein reiner MeshCore-Companion kann daher bei
der Suche auftauchen und wird beim Verbindungsaufbau als Gerät ohne
KISS-Dienst erkannt.

| GATT-Attribut | UUID | Verwendung |
| --- | --- | --- |
| Dienst | `670a10fa-ca81-4c7b-aaf3-8e50150fc5a5` | Diensterkennung |
| RX | `475c74dc-210f-4066-8db5-21980342ad3b` | ATT Write Request, bis 20 Byte je Request |
| TX | `a67b7a21-846c-4251-8321-c1d2dcc35ee4` | Notifications über den CCC |

KISS Port 0 Data (`00`) trägt AX.25 ohne FCS. Die Firmware fügt beim
Senden die FCS hinzu und entfernt sie bei der Ausgabe empfangener Frames.
Die Grenzwerte sind 182 Byte AX.25 beim Schreiben und 253 bei der
Ausgabe. Die App setzt Notifications als Bytestrom zusammen. Ein
angefangener Frame verfällt beim Trennen. Schreibrequests werden
einzeln bestätigt. Ein Fehler oder Timeout beendet die Sitzung und
löst keinen automatischen Sendeversuch aus.

## Geräteabnahme

Die Funkprüfungen für den Verbindungsdialog stehen im [Connected-Mode-Protokoll](packet-radio-rf-acceptance.md#connected-mode-040).

Der erste BLE-Test mit 0.3.0 (Build 4) auf dem Moto G77 bestätigte Scan,
Verbindung, KISS-Abo und erneutes Abonnieren nach Trennung am Heltec. Die
spätere Funkprüfung derselben Version lief mit einem zweiten Funkgerät.
[Funkprotokoll für UI-Frames](packet-radio-rf-acceptance.md#ui-frames-in-030)

Ein lokaler BlueZ-GATT-Testdienst mit NUS-Ankündigung und separatem
KISS-Dienst lieferte einen AX.25-UI-Frame in drei Notifications. Der
Monitor zeigte ihn einmal mit Quelle, SSID, Ziel, PID und Text. Der
Testdienst empfing den am Moto gesendeten UI-Frame in 20, 20 und 1 Byte.
Die zusammengefügten Bytes stimmten mit dem erwarteten KISS-Frame überein.
Das gespeicherte Testrufzeichen mit SSID blieb nach erneutem Öffnen der
Ansicht verfügbar und wurde nach der Prüfung vom Moto entfernt.

### Prüfschritte

- Installierte Signatur vor einem Update mit der Test-APK vergleichen
  und App-Start prüfen. Im Verbindungstab erst die normale
  MeshCore-Verbindung als Stichprobe prüfen. Für den KISS-Test den
  Heltec mit dem transparenten BLE-KISS-Profil verwenden.
- In Packet Radio Scan, Auswahl, PIN-Kopplung und CCC-Abo prüfen.
  Eigenes Rufzeichen und SSID setzen und nach erneutem Start kontrollieren.
- Mit einem zweiten ZInkPacket-Knoten auf derselben Funkstrecke in
  beiden Richtungen je einen unterscheidbaren UI-Testtext übertragen.
  Beim App-TX den FCS-bereinigten Frame am zweiten KISS-Endpunkt prüfen.
  Beim App-RX Quelle, Ziel, SSID, PID und Text im Monitor prüfen.
  Ein mehrteiliger Frame soll einmal vollständig erscheinen. Bei
  Firmware-Zählern sind `tx_queued`, `tx_sent` und Gegenstellen-RX
  getrennte Beobachtungen.
- Trennen und erneut verbinden. Das Notification-Abo und einen neuen
  Empfang prüfen. Ein gesonderter Negativtest kann am Testaufbau mitten
  im KISS-Frame trennen und prüfen, dass nach dem Reconnect kein Rest
  der früheren Sitzung als Frame erscheint.

Für einen Connected-Mode-Test zuerst eine direkte Verbindung aufbauen,
Text in beide Richtungen quittieren und von beiden Seiten je einmal
trennen. Bei einer verzögerten Quittung Wiederholung und
Duplikatunterdrückung prüfen. Für einen VIA-Funktest einen separaten
Digipeater einsetzen und den vollständig wiederholten Hin- und Rückweg
an den Endstationen prüfen.
