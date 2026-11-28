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
| 1. Fundament | Media Item, mocowanie, model danych, pakiety, zapis | w trakcie |
| 2. Multimedia | Import, biblioteka plików, cache, transfery, tekstury | – |
| 3. Interakcje | Podgląd stawiania, obrysy, odporność, brak efektów | – |
| 4. Transformacje | Skala, przesunięcie, obrót, pivot, alfa, strony, culling | – |
| 5. GUI | Centralny edytor, DragNumberField, zakładki, historia | – |
| 6. Multiplayer | Blokady, autozapis, synchronizacja | – |
| 7. Biblioteka | Kopiowanie, tooltip, import OP, zaznaczanie, usuwanie | – |
| 8. GIF i testy | Synchronizacja czasu, optymalizacja, testy łącza | – |
