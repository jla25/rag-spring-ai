package es.clavei.coworkrag.application;

/** Recorte del cuerpo del fragmento, sin las líneas de contexto. */
public final class Snippets {

    public static final int SNIPPET_CHARS = 240;

    private Snippets() {
    }

    public static String make(String text) {
        return make(text, SNIPPET_CHARS);
    }

    public static String make(String text, int maxChars) {
        String body = text;
        if (text.startsWith("Documento:") && text.contains("\n\n")) {
            body = text.substring(text.indexOf("\n\n") + 2);
        }
        body = String.join(" ", body.split("\\s+"));
        if (body.length() <= maxChars) {
            return body;
        }
        return body.substring(0, maxChars - 1).stripTrailing() + "…";
    }
}
