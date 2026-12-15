# Einrichtung auf dem eigenen Fernseher

Gebaut und getestet für einen Philips 55PUS7334 (Android TV 12, 2 GB RAM). Auf anderen Android-TVs läuft der
Launcher auch, die Debloat-Listen gelten aber nur für dieses Modell.

## Vorbereiten

Am Fernseher die Entwickleroptionen freischalten (Einstellungen → Geräteeinstellungen → Info, siebenmal OK auf
„Build“) und dort das USB-Debugging einschalten. Am Mac:

```bash
brew install openjdk@17 android-commandlinetools
sdkmanager --sdk_root=$HOME/Library/Android/sdk "platforms;android-34" "build-tools;34.0.0"
python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
echo 192.168.1.50 > .tv_host      # IP des Fernsehers, bleibt außerhalb von git
```

`adb` braucht es dafür nicht: `tools/tv.py` spricht das ADB-Protokoll selbst, `./tv '<Befehl>'` führt einen Befehl
auf dem Fernseher aus.

## Eigene Werte

Alles Persönliche steht in zwei Dateien, die git ignoriert. `launcher/local/res/values/local.xml` ersetzt beim Bauen
die neutralen Vorgaben aus `config.xml` und `greetings.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="greeting_names" translatable="false">Alex &amp; Sam</string>
    <string name="weather_latitude" translatable="false">52.5200</string>
    <string name="weather_longitude" translatable="false">13.4050</string>
    <string name="weather_place" translatable="false">Berlin</string>
    <string name="waste_ical_url" translatable="false">https://abfall.example/kalender-{year}.ics</string>
    <string-array name="birthdays" translatable="false">
        <item>Alex|1990-05-23</item>
    </string-array>
</resources>
```

Alle Schalter mit Erklärung stehen in `launcher/app/src/main/res/values/config.xml`. Ohne eigene Werte grüßt der
Launcher ohne Namen, zeigt das Wetter für Berlin und keinen Müllkalender.

## Home Assistant

```bash
cp launcher/homeassistant.example.json launcher/homeassistant.json
```

Adresse und Zugriffstoken eintragen; ein Benutzer ohne Administratorrechte reicht. Das Installationsskript überträgt
die Datei, der Launcher verschiebt sie auf dem Fernseher in seinen privaten Speicher. Unverschlüsseltes `http://`
akzeptiert er nur im Heimnetz.

Jeder Teil ist freiwillig. Was nicht in der Datei steht, erscheint auch nicht auf dem Fernseher.

| Schlüssel | Bedeutung |
|---|---|
| `url`, `token` | Home Assistant und ein langlebiges Zugriffstoken |
| `ca` | eigenes CA-Zertifikat (PEM), falls Home Assistant eines nutzt |
| `alerts` | Hinweise für Startseite, Karten und Bildschirmschoner |
| `buttons` | Knöpfe in der Zuhause-Karte: Szenen, Skripte, Automationen, Lichter, Schalter, Rollläden |
| `vacuum` | Saugroboter: `entity`, `name`, optional `message` für den Fehlertext |
| `music_only_home` | Personen; sind alle unterwegs, wird ihre Musik nicht angezeigt |
| `media` | Szenen für `play`, `pause`, `stop`; `only_when_dark` beschränkt sie auf abends |
| `tv_off` | Lichter, die beim Ausschalten angehen, zwischen `from_hour` und `until_hour` |

Ein Hinweis gilt, solange seine Entität in einem der Zustände aus `when` ist (Vorgabe `on`), ihr Zahlenwert unter
`below` oder über `above` liegt oder ihr Text `contains` enthält. `notify` zeigt ihn zusätzlich als Karte über anderen
Apps, `recent_min` ignoriert alte Meldungen, `until` beendet ihn, sobald eine andere Entität einen Zustand erreicht.
`{value}` und `{sensor.x}` setzen Werte in den Text ein.

## Bauen und installieren

```bash
cd launcher && ./build-and-install.sh
```

Das Skript verändert den Fernseher: Es installiert den Launcher, erteilt die nötigen Rechte, macht ihn zum
Startbildschirm, schaltet den von Google ab und stellt den DNS-Server des Fernsehers auf AdGuard um, der Werbung und
Tracker filtert.

| Schalter | Wirkung |
|---|---|
| `STOCK_LAUNCHER=none` | den bisherigen Startbildschirm eingeschaltet lassen |
| `PRIVATE_DNS=off` | die DNS-Einstellung nicht ändern |
| `INPUT_KEY_SERVICE=1` | die Eingabetaste der Fernbedienung öffnet das Eingänge-Menü |

## AirPlay

Freiwillig. Den Empfänger liefert eine eigene App, [android-airplay-server](https://github.com/jqssun/android-airplay-server)
(GPL-3). Ihr Code liegt nicht in diesem Repo: Das Skript lädt ihn, wendet `remote-control.patch` an, baut die App und
installiert sie auf dem Fernseher. Der Patch sorgt dafür, dass der Launcher sie ein- und ausschalten kann.

```bash
sdkmanager --sdk_root=$HOME/Library/Android/sdk "platforms;android-37" "ndk;27.0.12077973" "cmake;3.22.1"
```

```bash
cd airplay && TV_HOST=192.168.1.50 AIRPLAY_NAME="Fernseher" ./build-and-install.sh
```

`AIRPLAY_NAME` ist der Name, unter dem der Fernseher am iPhone erscheint. Launcher und Empfänger müssen mit demselben
Schlüssel signiert sein, also am selben Rechner bauen.

Danach steht in der Netzwerkkarte ein Schalter für AirPlay. Ist er an, am iPhone „Bildschirmsynchronisierung“ und den
Fernseher wählen. Der Empfänger schaltet sich drei Minuten nach dem Spiegeln wieder aus, ohne Verbindung nach zehn
Minuten.

## Aufräumen und rückgängig machen

```bash
tools/disable.sh debloat/philips-55pus7334.txt
```

```bash
tools/restore.sh debloat/philips-55pus7334.txt com.google.android.tvlauncher
```

Pakete werden nur abgeschaltet, nie gelöscht. `restore.sh` stellt den aufgezeichneten Zustand und den alten
Startbildschirm wieder her. Die Listen vor dem Einsatz auf einem anderen Modell durchsehen.

## Was das Haus verlässt

Open-Meteo und Bright Sky erhalten die Koordinaten, Bing und (beim Speedtest) Cloudflare die IP-Adresse, AdGuard die
DNS-Anfragen des Fernsehers. Der Zugriff auf Benachrichtigungen dient nur dazu, laufende Medien zu erkennen; gelesen
werden sie nicht. Das USB-Debugging nach der Einrichtung wieder ausschalten.

## Testhilfen

Die ersten drei funktionieren nur in einem Debug-Build, weil jede App auf dem Fernseher den Startbildschirm öffnen darf.

```bash
./tv "am start -n io.github.customhome.launcher/.home.MainActivity --es test_date 2026-12-24T19:00"
```

```bash
./tv "am start -n io.github.customhome.launcher/.home.MainActivity --ez test_waste_overlay true"
```

```bash
./tv "am start -n io.github.customhome.launcher/.home.MainActivity --es test_warning 'Sturmböen bis 18 Uhr'"
```

```bash
./tv "logcat -d -s TvHome.HA TvHome.HAMedia TvHome.HANotice"
```
