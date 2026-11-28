package es.clavei.coworkrag.application;

/** El modelo a veces envuelve el JSON en un fence Markdown. */
public final class JsonTexts {

    private JsonTexts() {
    }

    public static String unwrap(String text) {
        if (text == null) {
            return "";
        }
        String body = text.strip();
        if (body.startsWith("```")) {
            int newline = body.indexOf('\n');
            body = newline >= 0 ? body.substring(newline + 1) : body.substring(3);
            body = body.strip();
            if (body.endsWith("```")) {
                body = body.substring(0, body.length() - 3).strip();
            }
        }
        int start = body.indexOf('{');
        int end = body.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return body.substring(start, end + 1);
        }
        return body;
    }
}
