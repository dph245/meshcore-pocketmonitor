# Funkabnahme PocketMonitor 0.3.0

Datum: 11. Dezember 2026. PocketMonitor 0.3.0 (Build 4) auf dem Moto G77
verbindet sich per BLE-KISS mit dem Heltec V3. Der T1000-E hängt als
Gegenstation per USB-CDC-KISS am Rechner. Der Build für den T1000-E
setzt die vorhandenen ZInkPacket-KISS-Transporte per Kconfig zusammen.

## T1000-E-Firmware

ZInkPacket `df146ccd68ef1217e88d526416120e365ae87635`, Zephyr
`add26c03d61f469481fefca6256da82a3aff831a`, Zephyr SDK 1.0.1,
Target `t1000_e/nrf52840`. Die KISS-Bytes gehen über den USB-CDC-Port.
BLE-NUS steht für Funkprofil und Zähler zur Verfügung. Beim Build
ist RX-Duty-Cycling als Vorgabe ausgeschaltet. Bestehende Einstellungen
haben Vorrang, weshalb die Abnahme den Wert am laufenden Gerät liest.

Das verifizierte UF2 enthält 1.597 fortlaufende nRF52840-Blöcke ab
`0x27000`. Die Nutzdaten stimmen mit `zephyr.bin` überein. Das Image
belegt 408.824 Byte Flash und 239.768 Byte statisches RAM laut Linker.
SHA-256: `b60a192a6ce1d6a7396562a599efc6f3e58736dc41ca18be31098896af66de8d`.

Datensicherung und Flashen hat der Betreiber übernommen. Anschließend
meldete sich das T1000-E-Image am Rechner als „ZInkPacket T1000-E KISS“.

## Funkprofil

Der Ausgangsstand beider Geräte war `869.618,62.5,8,8`,
`get tx → 22`, `get radio.txband → off`, `get repeat → off` und
`get rxduty → 0`.

Für die Abnahme wurde auf beiden Geräten nach einem Neustart
`869.525,62.5,8,8` mit `rxduty=0` zurückgelesen. Für SF8 setzt der
Radioadapter eine Präambel mit 32 Symbolen. Die konfigurierte
TX-Leistung beträgt −9 dBm je Gerät. Der für die Abnahme begrenzte
Frequenzbereich der Firmware beträgt 869,450–869,600 MHz bei
100 Promille Airtime. Der Testkanal liegt im SRD-Band nach Eintrag 54
der [Bundesnetzagentur Vfg. 91/2025](https://www.bundesnetzagentur.de/DE/Fachthemen/Telekommunikation/Frequenzen/Allgemeinzuteilungen/_DL/vfg91_2025.pdf?__blob=publicationFile&v=3#page=17).
Die Funkleistung wurde nicht gemessen.

Der Companion-Handler für `tempradio` in
`zephcore/app/CompanionCLI.h` ist in dieser Revision ein Stub.
Die CLI kann auf den Befehl mit OK antworten. Für den Test wurden
deshalb die Funkparameter mit `set radio` gesetzt und nach einem
Neustart zurückgelesen.

## Nachweis

Verwendet wurden zwei synthetische Adressen, `PMTEST-1` am Moto und
`PMLAB-2` am T1000-E. Alle vier Frames waren direkte AX.25-UI-Frames mit
PID `F0`, ohne Digipeater. Der Text bestand jeweils aus dem
Richtungsmarker und dem Suffix `-48265-0123456789`.

| Uhrzeit (MEZ) | Phase | Richtung | Marker | Nachweis am Empfänger |
| --- | --- | --- | --- | --- |
| 10:54:27 | Erste BLE-Sitzung | T1000-E → Heltec → Moto | `PM030T1` | PocketMonitor zeigte Quelle, Ziel und vollständigen Text. |
| 10:54:48 | Erste BLE-Sitzung | Moto → Heltec → T1000-E | `PM030H1` | Über USB-KISS am T1000-E einmal bytegenau empfangen, 43 Byte. |
| 10:55:13 | Nach erneutem KISS-Abo | T1000-E → Heltec → Moto | `PM030T2` | PocketMonitor zeigte Quelle, Ziel und vollständigen Text. |
| 10:55:33 | Nach erneutem KISS-Abo | Moto → Heltec → T1000-E | `PM030H2` | Über USB-KISS am T1000-E einmal bytegenau empfangen, 43 Byte. |

Zwischen den Runden zeigte PocketMonitor zunächst „Getrennt“ und
nach erneutem Verbinden „KISS verbunden“. Die TX-Anzeige im Moto
belegt die BLE-Übergabe. Der Funknachweis stützt sich auf die
jeweils andere Station. Die Funkqualität unter Last wurde in
diesem Versuch nicht untersucht.

Die ausgelesenen KISS-Zähler starteten auf beiden Geräten bei null.
Nach beiden Runden meldeten der BLE-KISS-Port des Heltec und der
USB-KISS-Port des T1000-E jeweils `tx_queued=2`, `tx_rejected=0`,
`tx_sent=2`, `rx_forwarded=2` und `rx_dropped=0`.

## Zustand nach der Abnahme

Beide Geräte wurden auf das vorher ausgelesene Profil
`869.618,62.5,8,8` mit konfigurierten 22 dBm und `radio.txband=off`
zurückgestellt. Nach dem Neustart bestätigte die CLI alle drei Werte
und weiterhin `rxduty=0`. Bei der Frequenzumstellung meldete die
Firmware den vorgesehenen Reset der gelernten CAD-Statistik.

## Randbefund zur CLI

Auf dem Moto änderte die Bildschirmtastatur während der Eingabe unter
anderem `set radio` in `set Radio`. Die Firmware wies den veränderten
Befehl ab. PocketMonitor setzt im CLI-Eingabefeld bereits
`autoCorrectEnabled = false`. Konkrete Tastaturaktionen wie automatische
Großschreibung müssen bei einer CLI-Anpassung separat auf dem Moto
überprüft werden.
