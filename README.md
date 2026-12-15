# TV-Launcher

Ein eigener Startbildschirm für Android TV, der den Fernseher mit Home Assistant verbindet. Er läuft bei uns zu Hause täglich auf einem Philips-Fernseher mit 2 GB Arbeitsspeicher.

<img src="docs/screenshots/startseite.jpg" alt="Startseite mit Begrüßung, Wetter, Müllabfuhr, Hinweis aus der Wohnung und Apps">

<p>
  <img src="docs/screenshots/zuhause.jpg" alt="Zuhause-Karte mit Hinweisen und Lichtszenen" width="49%">
  <img src="docs/screenshots/hinweis-im-film.jpg" alt="Hinweis über einem laufenden Film: Trockner fertig" width="49%">
</p>
<p>
  <img src="docs/screenshots/wetter.jpg" alt="Wettervorhersage mit Warnung für morgen" width="49%">
  <img src="docs/screenshots/bildschirmschoner-1.jpg" alt="Bildschirmschoner mit Uhr, Wetter und laufender Musik" width="49%">
</p>

<details>
<summary>Weitere Ansichten</summary>

| | |
|---|---|
| ![Alle Apps](docs/screenshots/apps.jpg) Alle Apps | ![Müllkalender](docs/screenshots/muellkalender.jpg) Müllkalender |
| ![Pausebildschirm](docs/screenshots/pausebildschirm.jpg) Pausebildschirm | ![Nachtmodus](docs/screenshots/nachtmodus.jpg) Nachtmodus mit laufender Musik |
| ![Netzwerk](docs/screenshots/netzwerk.jpg) Netzwerk mit Speedtest | ![Hintergrund](docs/screenshots/hintergrund.jpg) Hintergrundfoto |
| ![Automationen](docs/screenshots/automationen.jpg) Automationen | ![Dock bearbeiten](docs/screenshots/dock-bearbeiten.jpg) Dock bearbeiten |
| ![Geburtstag](docs/screenshots/geburtstag.jpg) Geburtstag | ![Einstellungen](docs/screenshots/einstellungen.jpg) Einstellungen |

</details>

Die Screenshots kommen aus einem Emulator, Namen, Ort und Termine sind erfunden. Auf dem Fernseher wechselt der Hintergrund mit den Bing-Fotos des Tages. Hier sind es eigene Bilder, weil die Rechte an den Fotos bei anderen liegen.

## Was kann der Launcher

- **Startseite:** Lieblings-Apps im Dock, alle weiteren darunter. Oben Uhrzeit, Wetter, die nächste Müllabfuhr und eine Begrüßung, die Tageszeit, Feiertage und Geburtstage kennt. Der Hintergrund wechselt mit den Bing-Fotos des Tages.
- **Hinweise aus der Wohnung:** Gezeigt wird nur, was gerade vom Normalen abweicht, etwa „Balkontür offen“ oder „Trockner bis 20:40“. Wichtiges erscheint 15 Sekunden lang auch über einem laufenden Film.
- **Licht zum Film:** Startet ein Film, stellt sich das Licht um. Bei Pause wird es heller, am Ende geht es zurück. Beim Ausschalten am späten Abend gehen die Bettlampen an.
- **Saugroboter:** Während er fährt, lässt er sich vom Sofa aus anhalten oder zur Station schicken. Bleibt er stecken, steht der Grund auf dem Fernseher.
- **Wetter und Müll:** Vorhersage und amtliche Warnungen des DWD. Am Abend vor der Abholung erinnert eine Karte an die Tonne.
- **Musik und Video:** laufender Titel mit Cover und Steuerung, dazu ein Bildschirmschoner mit Uhr und Fotos. Ein länger pausierter Film bekommt einen Pausebildschirm.
- **AirPlay:** iPhone, iPad oder Mac auf den Fernseher spiegeln. Den Empfänger schaltet man in der Netzwerkkarte ein, nach dem Spiegeln geht er von selbst wieder aus.
- **Alles mit der Fernbedienung:** Netzwerk mit Speedtest, HDMI-Eingänge, Hintergrund, Nachtmodus und jede Automation einzeln schaltbar.
- **Aufräumen:** Skripte schalten vorinstallierte Dienste des Fernsehers ab und auf Wunsch wieder ein. Auf dem Philips gibt das rund 160 MB Arbeitsspeicher frei.

## Wozu der Launcher

Mit 2 GB Arbeitsspeicher ist der Fernseher über die Jahre immer langsamer geworden, und auf dem Startbildschirm waren hauptsächlich Empfehlungen zu sehen. Ich wollte etwas Schnelles, auf dem nur das steht, was wir auch wirklich brauchen.

Außerdem läuft bei uns sowieso alles über Home Assistant. Wenn der Trockner fertig ist oder die Tonne raus muss, kann der Fernseher das auch direkt anzeigen und keiner muss dafür zum Handy greifen.

## Entscheidungen und warum

| Entscheidung | Warum |
|---|---|
| Nur Abweichungen anzeigen | Ist alles in Ordnung, sieht man nur ein Haussymbol. Auf dem Fernseher soll nur stehen, worum man sich gerade kümmern muss. |
| Jede Automation einzeln abschaltbar, direkt am Fernseher | Wer gerade davor sitzt, kann selbst entscheiden und braucht dafür keine App und keinen Rechner. |
| Reines Java ohne große UI-Bibliothek | Der Launcher läuft immer mit, und der Speicher ist knapp. Die fertige App ist rund 0,3 MB groß. |
| Möglichst wenige Abfragen | Eine Anfrage liest alle Zustände der Wohnung auf einmal. Das hält Fernseher und Netzwerk ruhig. |
| Dienste abschalten statt löschen | Jeder Schritt lässt sich zurücknehmen. Das Skript merkt sich vorher den Ausgangszustand. |
| Persönliche Werte und Zugangsdaten außerhalb des Codes | Namen, Ort und Token liegen in lokalen Dateien, die nie im Repo landen. |

## KI-Disclaimer

Das Projekt ist mit Claude Code entstanden. Anforderungen, Architektur und Abnahme lagen bei mir, die Umsetzung habe ich größtenteils über die KI machen lassen.

- **Kurze Schritte:** lieber kleine Änderungen, die sich sofort prüfen lassen.
- **CI/CD:** Tests und Build laufen automatisch, danach prüfe ich die Änderungen auf dem echten Fernseher.

## Technik

Java 17 · Android TV (ab Android 8) · Gradle · Home Assistant REST API · Open-Meteo · Bright Sky (DWD) · iCal · GitHub Actions

- Rund 9.000 Zeilen Java
- Keine Bibliotheken außer zwei kleinen von AndroidX
- CI mit Tests und Build

## Auf den eigenen Fernseher

Eine fertige APK gibt es nicht, weil jeder seine eigenen Werte (Ort, Müllkalender, Geräte) mit einbaut. Wie das geht, steht in [docs/einrichtung.md](docs/einrichtung.md). Getestet ist der Launcher auf einem Philips 55PUS7334.

## Projektstruktur

```
launcher/app/src/
  main/       der Launcher: ein Paket je Funktion (home, menu, media, clock, homeassistant, weather, waste, photo …)
  test/       Unit-Tests
debloat/      Listen der abschaltbaren Dienste
tools/        Verbindung zum Fernseher, Debloat
airplay/      Build-Skript und Anpassung für einen AirPlay-Empfänger
```

## Weitere Projekte

- **[Smart-Home-Dashboard](https://github.com/MatLuscas/smart-home-dashboard-demo)** (Angular): eigene Oberfläche für Home Assistant, Demo mit simulierten Daten
- **[matterbridge-miot-vacuum](https://github.com/MatLuscas/matterbridge-miot-vacuum)** (TypeScript): Matter-Plugin, das den Saugroboter aus Home Assistant mit Räumen und Reinigungsmodi in Apple Home bringt

## Grundlage und Lizenz

Der Launcher baut auf [CleanYourTV](https://github.com/Gathin23/cleanyourtv) und [CleanXiaomiTV](https://github.com/majnioui/CleanXiaomiTV) auf. Beide stehen unter der MIT-Lizenz, dieses Projekt auch, siehe [LICENSE](LICENSE). Ausnahme ist der Patch für den AirPlay-Empfänger in `airplay/`: Er ändert ein GPL-3-Projekt und steht deshalb selbst unter [GPL-3](airplay/LICENSE). Alle Quellen stehen in [NOTICE.md](NOTICE.md).

---

https://github.com/MatLuscas
