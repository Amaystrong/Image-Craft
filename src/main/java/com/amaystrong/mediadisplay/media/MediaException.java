package com.amaystrong.mediadisplay.media;

/** Błąd importu/walidacji z kluczem tłumaczenia, wyświetlany graczowi bez przerywania gry. */
public class MediaException extends Exception {
    private final String translationKey;
    private final Object[] args;

    public MediaException(String translationKey, Object... args) {
        super(translationKey);
        this.translationKey = translationKey;
        this.args = args;
    }

    public String translationKey() {
        return translationKey;
    }

    public Object[] args() {
        return args;
    }
}
