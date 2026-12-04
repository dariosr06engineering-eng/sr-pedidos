package com.proyecto.backend.pago;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Comprobación de la firma de los avisos de Stripe, sin conexión: se firman los avisos igual que
 * lo hace Stripe (HMAC-SHA256 de "marca_de_tiempo.cuerpo" con el secreto whsec_…).
 */
@DisplayName("Stripe: firma de los avisos (webhook)")
class StripePasarelaTest {

    private static final String SECRETO = "whsec_secreto_de_prueba";
    private final StripePasarela stripe = new StripePasarela("sk_test_clave_falsa", SECRETO, "");

    private static String evento(String tipo, String id) {
        return "{\"id\":\"evt_1\",\"object\":\"event\",\"type\":\"" + tipo + "\","
                + "\"data\":{\"object\":{\"id\":\"" + id + "\",\"object\":\"checkout.session\"}}}";
    }

    private static String firmar(String cuerpo, String secreto, long marca) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secreto.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String v1 = HexFormat.of().formatHex(mac.doFinal((marca + "." + cuerpo).getBytes(StandardCharsets.UTF_8)));
        return "t=" + marca + ",v1=" + v1;
    }

    private static long ahora() {
        return System.currentTimeMillis() / 1000;
    }

    @Test
    @DisplayName("un aviso de pago completado bien firmado devuelve el cobro")
    void avisoValido() throws Exception {
        String cuerpo = evento("checkout.session.completed", "cs_test_abc");
        String firma = firmar(cuerpo, SECRETO, ahora());

        assertThat(stripe.sesionDelAviso(cuerpo, Map.of("Stripe-Signature", firma)::get)).contains("cs_test_abc");
    }

    @Test
    @DisplayName("también vale el aviso de un pago que se confirma más tarde")
    void avisoAsincrono() throws Exception {
        String cuerpo = evento("checkout.session.async_payment_succeeded", "cs_test_xyz");
        assertThat(stripe.sesionDelAviso(cuerpo, Map.of("Stripe-Signature", firmar(cuerpo, SECRETO, ahora()))::get))
                .contains("cs_test_xyz");
    }

    @Test
    @DisplayName("otros avisos (p. ej. cobro caducado) se aceptan pero no hacen nada")
    void otrosAvisos() throws Exception {
        String cuerpo = evento("checkout.session.expired", "cs_test_abc");
        assertThat(stripe.sesionDelAviso(cuerpo, Map.of("Stripe-Signature", firmar(cuerpo, SECRETO, ahora()))::get))
                .isEmpty();
    }

    @Test
    @DisplayName("firmado con otro secreto: se rechaza")
    void otroSecreto() throws Exception {
        String cuerpo = evento("checkout.session.completed", "cs_test_abc");
        String firma = firmar(cuerpo, "whsec_de_otro", ahora());
        assertThatThrownBy(() -> stripe.sesionDelAviso(cuerpo, Map.of("Stripe-Signature", firma)::get))
                .isInstanceOf(AvisoNoValidoException.class);
    }

    @Test
    @DisplayName("si se cambia el cuerpo después de firmarlo: se rechaza")
    void cuerpoManipulado() throws Exception {
        String firma = firmar(evento("checkout.session.completed", "cs_test_abc"), SECRETO, ahora());
        String otro = evento("checkout.session.completed", "cs_test_OTRO");
        assertThatThrownBy(() -> stripe.sesionDelAviso(otro, Map.of("Stripe-Signature", firma)::get))
                .isInstanceOf(AvisoNoValidoException.class);
    }

    @Test
    @DisplayName("un aviso antiguo (más de 5 minutos, posible repetición maliciosa): se rechaza")
    void avisoAntiguo() throws Exception {
        String cuerpo = evento("checkout.session.completed", "cs_test_abc");
        String firma = firmar(cuerpo, SECRETO, ahora() - 3600);
        assertThatThrownBy(() -> stripe.sesionDelAviso(cuerpo, Map.of("Stripe-Signature", firma)::get))
                .isInstanceOf(AvisoNoValidoException.class);
    }

    @Test
    @DisplayName("sin firma o sin secreto configurado: se rechaza")
    void sinFirma() {
        String cuerpo = evento("checkout.session.completed", "cs_test_abc");
        assertThatThrownBy(() -> stripe.sesionDelAviso(cuerpo, Map.<String, String>of()::get))
                .isInstanceOf(AvisoNoValidoException.class);

        StripePasarela sinSecreto = new StripePasarela("sk_test_clave_falsa", "", "");
        assertThatThrownBy(() -> sinSecreto.sesionDelAviso(cuerpo, Map.of("Stripe-Signature", "t=1,v1=00")::get))
                .isInstanceOf(AvisoNoValidoException.class);
    }

    @Test
    @DisplayName("sin clave secreta no está configurada (la web no acepta pedidos)")
    void sinClave() {
        assertThat(new StripePasarela("", "", "").configurada()).isFalse();
        assertThat(stripe.configurada()).isTrue();
    }

    @Test
    @DisplayName("STRIPE_METODOS_PAGO con un método desconocido impide arrancar (error de configuración)")
    void metodoDesconocido() {
        assertThatThrownBy(() -> new StripePasarela("sk_test_x", "", "card,inventado"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inventado");
        assertThat(new StripePasarela("sk_test_x", "", "card, bizum").configurada()).isTrue();
    }
}
