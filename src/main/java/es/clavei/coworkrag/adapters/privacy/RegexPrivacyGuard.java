package es.clavei.coworkrag.adapters.privacy;

import es.clavei.coworkrag.domain.model.RedactionResult;
import es.clavei.coworkrag.domain.port.PrivacyGuard;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Enmascara identificadores mexicanos y datos de contacto en la pregunta. Sin modelo ni red.
 * Orden: correo, CURP (antes que RFC), RFC, números.
 */
public final class RegexPrivacyGuard implements PrivacyGuard {

    private static final int IGNORE_UNICODE =
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;

    private static final Pattern EMAIL =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern CURP =
            Pattern.compile("\\b[A-Z]{4}\\d{6}[HM][A-Z]{5}[A-Z0-9]\\d\\b", IGNORE_UNICODE);
    private static final Pattern RFC =
            Pattern.compile("\\b[A-ZÑ&]{3,4}\\d{6}[A-Z0-9]{3}\\b", IGNORE_UNICODE);
    private static final Pattern NUMBER =
            Pattern.compile("(?<![\\w+])\\+?\\(?\\d[\\d\\s().-]{7,}\\d(?!\\w)", Pattern.UNICODE_CHARACTER_CLASS);

    @Override
    public RedactionResult redact(String text) {
        List<String> found = new ArrayList<>();
        String masked = EMAIL.matcher(text).replaceAll(match -> mask(found, "EMAIL"));
        masked = CURP.matcher(masked).replaceAll(match -> mask(found, "CURP"));
        masked = RFC.matcher(masked).replaceAll(match -> mask(found, "RFC"));
        masked = NUMBER.matcher(masked).replaceAll(match -> {
            String kind = classifyNumber(match.group().replaceAll("\\D", ""));
            return kind == null ? match.group() : mask(found, kind);
        });
        return new RedactionResult(masked, found);
    }

    public static boolean luhnValid(String digits) {
        int total = 0;
        for (int position = 0; position < digits.length(); position++) {
            int value = digits.charAt(digits.length() - 1 - position) - '0';
            if (position % 2 == 1) {
                value = value > 4 ? value * 2 - 9 : value * 2;
            }
            total += value;
        }
        return total % 10 == 0;
    }

    public static String classifyNumber(String digits) {
        int length = digits.length();
        if (length == 18) {
            return "CLABE";
        }
        if (length >= 13 && length <= 19 && luhnValid(digits)) {
            return "TARJETA";
        }
        if (length == 11) {
            return "NSS";
        }
        if (length == 10 || (length == 12 && digits.startsWith("52"))) {
            return "TELEFONO";
        }
        return null;
    }

    private static String mask(List<String> found, String kind) {
        if (!found.contains(kind)) {
            found.add(kind);
        }
        return "[" + kind + "]";
    }
}
