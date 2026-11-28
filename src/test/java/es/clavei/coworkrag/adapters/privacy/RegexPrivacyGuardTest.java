package es.clavei.coworkrag.adapters.privacy;

import es.clavei.coworkrag.domain.model.RedactionResult;
import es.clavei.coworkrag.domain.port.PrivacyGuard;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;

class RegexPrivacyGuardTest {

    private static final RegexPrivacyGuard GUARD = new RegexPrivacyGuard();

    @ParameterizedTest
    @MethodSource("maskCases")
    void masksEachKind(String text, String masked, List<String> kinds) {
        RedactionResult result = GUARD.redact(text);
        assertThat(result.text()).isEqualTo(masked);
        assertThat(result.redactions()).isEqualTo(kinds);
    }

    static Stream<Arguments> maskCases() {
        return Stream.of(
                Arguments.of(
                        "Mi RFC es GODE561231GR8, ¿cuándo me pagan la nómina?",
                        "Mi RFC es [RFC], ¿cuándo me pagan la nómina?",
                        List.of("RFC")),
                Arguments.of("rfc de empresa: abc010203xy1", "rfc de empresa: [RFC]", List.of("RFC")),
                Arguments.of("Mi CURP es GODE561231HDFRRN09", "Mi CURP es [CURP]", List.of("CURP")),
                Arguments.of("curp gode561231hdfrrn09", "curp [CURP]", List.of("CURP")),
                Arguments.of("Mi NSS es 12345678901", "Mi NSS es [NSS]", List.of("NSS")),
                Arguments.of("CLABE 002180700123456789", "CLABE [CLABE]", List.of("CLABE")),
                Arguments.of("tarjeta 4111 1111 1111 1111", "tarjeta [TARJETA]", List.of("TARJETA")),
                Arguments.of("tarjeta 4111-1111-1111-1111.", "tarjeta [TARJETA].", List.of("TARJETA")),
                Arguments.of("escríbeme a juan.perez+rh@gmail.com", "escríbeme a [EMAIL]", List.of("EMAIL")),
                Arguments.of("llámame al 55 1234 5678", "llámame al [TELEFONO]", List.of("TELEFONO")),
                Arguments.of("o al +52 (55) 1234-5678", "o al [TELEFONO]", List.of("TELEFONO")),
                Arguments.of("móvil 5512345678", "móvil [TELEFONO]", List.of("TELEFONO")));
    }

    @Test
    void eachKindIsReportedOnceInDetectionOrder() {
        RedactionResult result =
                GUARD.redact("RFC GODE561231GR8, tel 5512345678, otro tel 5587654321, correo a@b.mx");
        assertThat(result.text()).isEqualTo("RFC [RFC], tel [TELEFONO], otro tel [TELEFONO], correo [EMAIL]");
        assertThat(result.redactions()).containsExactly("EMAIL", "RFC", "TELEFONO");
    }

    @Test
    void curpIsNotReportedAsRfc() {
        assertThat(GUARD.redact("GODE561231HDFRRN09").redactions()).containsExactly("CURP");
    }

    @ParameterizedTest
    @MethodSource("ordinaryText")
    void ordinaryTextIsLeftAlone(String text) {
        assertThat(GUARD.redact(text).text()).isEqualTo(text);
        assertThat(GUARD.redact(text).redactions()).isEmpty();
    }

    static Stream<String> ordinaryText() {
        return Stream.of(
                "¿Cuántos días de vacaciones tengo en mi primer año?",
                "El apoyo es de 6,000 MXN cada 3 años",
                "Vigente desde 2025-07-01, 30 días naturales, 1.5 salarios",
                "Política RH-POL-011 v2.0",
                "Pedido 4111111111111112",
                "Código postal 03100");
    }

    @Test
    void luhn() {
        assertThat(RegexPrivacyGuard.luhnValid("4111111111111111")).isTrue();
        assertThat(RegexPrivacyGuard.luhnValid("79927398713")).isTrue();
        assertThat(RegexPrivacyGuard.luhnValid("4111111111111112")).isFalse();
    }

    @ParameterizedTest
    @MethodSource("numberKinds")
    void classifyNumber(String digits, String kind) {
        assertThat(RegexPrivacyGuard.classifyNumber(digits)).isEqualTo(kind);
    }

    static Stream<Arguments> numberKinds() {
        return Stream.of(
                Arguments.of("002180700123456789", "CLABE"),
                Arguments.of("4111111111111111", "TARJETA"),
                Arguments.of("12345678901", "NSS"),
                Arguments.of("5512345678", "TELEFONO"),
                Arguments.of("525512345678", "TELEFONO"),
                Arguments.of("20251231", null),
                Arguments.of("123456789012", null));
    }

    @Test
    void noopGuardMasksNothing() {
        RedactionResult result = new NoopPrivacyGuard().redact("Mi RFC es GODE561231GR8");
        assertThat(result.text()).isEqualTo("Mi RFC es GODE561231GR8");
        assertThat(result.redactions()).isEmpty();
    }

    @Test
    void factoryFollowsPrivacyGuardEnabled() {
        PrivacyGuard enabled = PrivacyGuards.create(true);
        PrivacyGuard disabled = PrivacyGuards.create(false);
        assertThat(enabled).isInstanceOf(RegexPrivacyGuard.class).isInstanceOf(PrivacyGuard.class);
        assertThat(disabled).isInstanceOf(NoopPrivacyGuard.class).isInstanceOf(PrivacyGuard.class);
    }
}
