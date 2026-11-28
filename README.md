# MediaDisplay (ImageCraft)

Mod do Minecrafta **Forge 1.20.1**: zdjęcia (PNG, JPG) i animowane GIF-y w świecie, wspólna biblioteka serwera,
edytor transformacji i trwały lokalny cache. Specyfikacja: *MediaDisplay – Specyfikacja v1.4*.

## Budowanie

Wymaga JDK 17.

```
./gradlew build
```

Gotowy plik: `build/libs/mediadisplay-<wersja>.jar`. Każdy push buduje jar w GitHub Actions
(zakładka *Actions* → ostatni przebieg → artefakt `mediadisplay-jar`).

## Stan prac

| Etap | Zakres | Stan |
|---|---|---|
| 1. Fundament | Media Item, mocowanie, model danych, pakiety, zapis | gotowe |
| 2. Multimedia | Import, biblioteka plików, cache, transfery, tekstury | gotowe |
| 3. Interakcje | Podgląd stawiania, obrysy, odporność, brak efektów | w trakcie |
| 4. Transformacje | Skala, przesunięcie, obrót, pivot, alfa, strony, culling | – |
| 5. GUI | Centralny edytor, DragNumberField, zakładki, historia | – |
| 6. Multiplayer | Blokady, autozapis, synchronizacja | – |
| 7. Biblioteka | Kopiowanie, tooltip, import OP, zaznaczanie, usuwanie | – |
| 8. GIF i testy | Synchronizacja czasu, optymalizacja, testy łącza | – |

## Komendy (tymczasowo, do czasu GUI)

- `/mediadisplay import <url>` – OP: import obrazu z bezpośredniego linku do biblioteki serwera
- `/mdupload <ścieżka>` – OP: przesłanie pliku z dysku (komenda klienta)
- `/mediadisplay list` – ostatnie materiały w bibliotece
- `/mediadisplay give <nazwa|id>` – Media Item z wybranym materiałem

## Pliki

- Serwer: `world/mediadisplay/` (`files/`, `thumbnails/`, `library.json`), limity w `world/serverconfig/mediadisplay-server.toml`
- Klient: `mediadisplay/cache/` w folderze instancji, ustawienia w `config/mediadisplay-client.toml`
