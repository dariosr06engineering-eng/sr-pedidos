package com.proyecto.backend.pago;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.stripe.StripeClient;
import com.stripe.exception.IdempotencyException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Charge;
import com.stripe.model.PaymentIntent;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.PaymentIntentCaptureParams;
import com.stripe.param.PaymentIntentUpdateParams;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionRetrieveParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Pasarela de pago Stripe (Stripe Checkout: página de pago alojada por Stripe).
 *
 * - Tarjetas (y Apple Pay / Google Pay, que son tarjetas): cobro en dos pasos
 *   (payment_method_options.card.capture_method = manual). Al pagar solo se autoriza; el servidor
 *   cobra después lo que se puede servir.
 * - Los métodos sin cobro en dos pasos (Bizum) se cobran directamente.
 * - Los métodos de pago que se ofrecen se fijan con STRIPE_METODOS_PAGO (por defecto "card":
 *   tarjeta, que incluye Apple Pay y Google Pay; con Bizum activado en Stripe, "card,bizum").
 *   Si se deja vacío, Stripe ofrece todos los activados en su panel (en una cuenta nueva incluye
 *   Klarna, Bancontact… que no tienen sentido aquí). Solo métodos que confirman el pago al momento.
 *
 * Claves (variables de entorno, nunca en el código):
 *   STRIPE_SECRET_KEY      sk_test_… (pruebas) o sk_live_… (real)
 *   STRIPE_WEBHOOK_SECRET  whsec_… para comprobar la firma de los avisos de Stripe
 */
@Component
@ConditionalOnProperty(name = "app.pago.pasarela", havingValue = "stripe", matchIfMissing = true)
public class StripePasarela implements PasarelaPago {

    private static final Logger log = LoggerFactory.getLogger(StripePasarela.class);

    /** Avisos que indican que el cliente ha pagado (o autorizado) en la página de Stripe. */
    private static final Set<String> AVISOS_DE_PAGO = Set.of(
            "checkout.session.completed", "checkout.session.async_payment_succeeded");

    static final String META_PEDIDO = "pedido";
    static final String META_INCLUIDOS = "incluidos";

    private final StripeClient cliente;
    private final boolean modoReal;
    private final String secretoAviso;
    private final List<SessionCreateParams.AllowedPaymentMethodType> metodos;

    public StripePasarela(@Value("${app.pago.stripe.clave-secreta:}") String claveSecreta,
                          @Value("${app.pago.stripe.secreto-aviso:}") String secretoAviso,
                          @Value("${app.pago.stripe.metodos:}") String metodos) {
        String clave = claveSecreta == null ? "" : claveSecreta.trim();
        this.cliente = clave.isEmpty() ? null : new StripeClient(clave);
        this.secretoAviso = secretoAviso == null ? "" : secretoAviso.trim();
        this.metodos = leerMetodos(metodos);
        this.modoReal = clave.startsWith("sk_live_") || clave.startsWith("rk_live_");

        if (clave.isEmpty()) {
            log.warn("Pagos online DESACTIVADOS: falta STRIPE_SECRET_KEY. La web no aceptará pedidos hasta definirla.");
        } else if (clave.startsWith("sk_test_") || clave.startsWith("rk_test_")) {
            log.info("Stripe en MODO DE PRUEBA: no se mueve dinero real.");
        } else {
            log.info("Stripe en MODO REAL: los pagos son cobros de verdad.");
        }
        if (this.secretoAviso.isEmpty() && !clave.isEmpty()) {
            log.warn("Falta STRIPE_WEBHOOK_SECRET: no se aceptarán los avisos de Stripe. Los pedidos se confirmarán "
                    + "solo cuando el cliente vuelva a la web; si cierra la página antes, no se le cobrará.");
        }
    }

    private static List<SessionCreateParams.AllowedPaymentMethodType> leerMetodos(String texto) {
        List<SessionCreateParams.AllowedPaymentMethodType> lista = new ArrayList<>();
        if (texto == null || texto.isBlank()) return lista;   // los activados en el panel de Stripe
        for (String m : texto.split(",")) {
            String valor = m.trim().toLowerCase(Locale.ROOT);
            if (valor.isEmpty()) continue;
            lista.add(Arrays.stream(SessionCreateParams.AllowedPaymentMethodType.values())
                    .filter(t -> valor.equals(t.getValue()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "STRIPE_METODOS_PAGO: método de pago desconocido «" + valor + "» (p. ej. card, bizum).")));
        }
        return lista;
    }

    @Override
    public String nombre() {
        return "stripe";
    }

    @Override
    public boolean configurada() {
        return cliente != null;
    }

    @Override
    public boolean modoReal() {
        return modoReal;
    }

    private StripeClient cliente() {
        if (cliente == null) throw new PasarelaException("Los pagos online no están disponibles ahora mismo. No se ha realizado ningún cargo.");
        return cliente;
    }

    @Override
    public SesionPago crearSesion(NuevoCobro cobro, String claveIdempotencia) {
        SessionCreateParams.Builder b = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setLocale(SessionCreateParams.Locale.ES)
                .setSuccessUrl(cobro.urlExito())
                .setCancelUrl(cobro.urlCancelacion())
                .setCustomerEmail(cobro.email())
                // Respaldo del tiempo límite (Stripe no deja menos de 30 minutos); el cierre a los
                // pocos minutos lo hace CaducadorPagos
                .setExpiresAt(cobro.caducaEn().getEpochSecond())
                .setPaymentIntentData(SessionCreateParams.PaymentIntentData.builder()
                        .setDescription(cobro.descripcion())
                        .build())
                // Tarjetas: solo se autoriza al pagar; se cobra después lo que se puede servir
                .setPaymentMethodOptions(SessionCreateParams.PaymentMethodOptions.builder()
                        .setCard(SessionCreateParams.PaymentMethodOptions.Card.builder()
                                .setCaptureMethod(SessionCreateParams.PaymentMethodOptions.Card.CaptureMethod.MANUAL)
                                .build())
                        .build());
        cobro.metadatos().forEach(b::putMetadata);
        metodos.forEach(b::addAllowedPaymentMethodType);
        for (LineaCobro l : cobro.lineas()) {
            b.addLineItem(SessionCreateParams.LineItem.builder()
                    .setQuantity((long) l.cantidad())
                    .setPriceData(SessionCreateParams.LineItem.PriceData.builder()
                            .setCurrency("eur")
                            .setUnitAmount(l.precioUnitarioCentimos())
                            .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                                    .setName(l.nombre())
                                    .build())
                            .build())
                    .build());
        }
        try {
            Session s = cliente().v1().checkout().sessions().create(b.build(),
                    RequestOptions.builder().setIdempotencyKey("cobro-" + claveIdempotencia).build());
            return new SesionPago(s.getId(), s.getUrl());
        } catch (IdempotencyException e) {
            throw new ClaveYaUsadaException();
        } catch (StripeException e) {
            log.error("Stripe: no se ha podido crear el cobro ({} {}): {}", e.getStatusCode(), e.getCode(), e.getMessage());
            throw new PasarelaException("No se ha podido iniciar el pago. Inténtalo de nuevo en unos minutos. "
                    + "No se ha realizado ningún cargo.", e);
        }
    }

    @Override
    public EstadoCobro consultar(String sesionId) {
        Session s;
        try {
            s = cliente().v1().checkout().sessions().retrieve(sesionId, SessionRetrieveParams.builder()
                    .addExpand("payment_intent")
                    .addExpand("payment_intent.latest_charge")
                    .build());
        } catch (InvalidRequestException e) {
            if (Integer.valueOf(404).equals(e.getStatusCode())) throw new SesionPagoNoEncontradaException();
            throw errorDeConsulta(e);
        } catch (StripeException e) {
            throw errorDeConsulta(e);
        }

        Map<String, String> metadatos = s.getMetadata() == null ? Map.of() : s.getMetadata();
        PaymentIntent pi = s.getPaymentIntentObject();
        if ("expired".equals(s.getStatus())) {
            return new EstadoCobro(s.getId(), Estado.NO_COMPLETADO, null, 0, null, metadatos, null, 0);
        }
        if (pi == null) {
            return new EstadoCobro(s.getId(), Estado.PENDIENTE, null, 0, null, metadatos, null, 0);
        }
        Estado estado = switch (pi.getStatus() == null ? "" : pi.getStatus()) {
            case "requires_capture" -> Estado.AUTORIZADO;
            case "succeeded" -> Estado.COBRADO;
            case "canceled" -> Estado.NO_COMPLETADO;
            default -> Estado.PENDIENTE;    // requires_payment_method, requires_action, processing…
        };
        Map<String, String> metaPago = pi.getMetadata() == null ? Map.of() : pi.getMetadata();
        long importe = pi.getAmount() == null ? 0 : pi.getAmount();
        Charge cargo = pi.getLatestChargeObject();
        long pagadoEn = cargo == null || cargo.getCreated() == null ? 0 : cargo.getCreated();
        return new EstadoCobro(s.getId(), estado, pi.getId(), importe, metodo(cargo),
                metadatos, metaPago.get(META_INCLUIDOS), pagadoEn);
    }

    private static PasarelaException errorDeConsulta(StripeException e) {
        log.error("Stripe: no se ha podido consultar el cobro ({} {}): {}", e.getStatusCode(), e.getCode(), e.getMessage());
        return new PasarelaException("No se ha podido comprobar el pago ahora mismo. Vuelve a intentarlo en unos segundos.", e);
    }

    /** TARJETA, APPLE_PAY, GOOGLE_PAY, BIZUM… según el método con el que se pagó. */
    static String metodo(Charge cargo) {
        if (cargo == null || cargo.getPaymentMethodDetails() == null) return "TARJETA";
        Charge.PaymentMethodDetails d = cargo.getPaymentMethodDetails();
        String tipo = d.getType() == null ? "" : d.getType();
        if ("card".equals(tipo)) {
            if (d.getCard() != null && d.getCard().getWallet() != null && d.getCard().getWallet().getType() != null) {
                return d.getCard().getWallet().getType().toUpperCase(Locale.ROOT);   // APPLE_PAY, GOOGLE_PAY…
            }
            return "TARJETA";
        }
        return tipo.isEmpty() ? "TARJETA" : tipo.toUpperCase(Locale.ROOT);           // BIZUM…
    }

    @Override
    public Optional<String> sesionDelAviso(String cuerpo, Function<String, String> cabecera) {
        if (secretoAviso.isEmpty()) {
            throw new AvisoNoValidoException("Falta STRIPE_WEBHOOK_SECRET: no se pueden comprobar los avisos de Stripe.");
        }
        String firma = cabecera.apply("Stripe-Signature");
        if (firma == null || firma.isBlank()) throw new AvisoNoValidoException("Aviso sin firma.");
        try {
            Webhook.constructEvent(cuerpo, firma, secretoAviso);   // comprueba firma y antigüedad (5 min)
        } catch (SignatureVerificationException e) {
            throw new AvisoNoValidoException("La firma del aviso no es válida.");
        } catch (RuntimeException e) {
            throw new AvisoNoValidoException("El aviso no es un evento de Stripe válido.");
        }
        // El evento se lee a mano (solo tipo e id): así no depende de la versión de la API de la cuenta
        JsonObject evento = JsonParser.parseString(cuerpo).getAsJsonObject();
        if (!AVISOS_DE_PAGO.contains(texto(evento, "type"))) return Optional.empty();
        JsonElement datos = evento.get("data");
        if (datos == null || !datos.isJsonObject()) return Optional.empty();
        JsonElement objeto = datos.getAsJsonObject().get("object");
        if (objeto == null || !objeto.isJsonObject()) return Optional.empty();
        String id = texto(objeto.getAsJsonObject(), "id");
        return id == null || id.isBlank() ? Optional.empty() : Optional.of(id);
    }

    private static String texto(JsonObject o, String campo) {
        JsonElement e = o.get(campo);
        return e == null || !e.isJsonPrimitive() ? null : e.getAsString();
    }

    @Override
    public void cobrar(String referenciaPago, List<LineaCobro> lineas, String numeroPedido, String incluidos) {
        // Checkout guarda en el pago el desglose de productos; al cobrar solo una parte, Stripe exige
        // que el desglose coincida con lo que se cobra, así que se envía el de lo que de verdad se cobra.
        PaymentIntentCaptureParams.AmountDetails.Builder desglose = PaymentIntentCaptureParams.AmountDetails.builder();
        for (LineaCobro l : lineas) {
            desglose.addLineItem(PaymentIntentCaptureParams.AmountDetails.LineItem.builder()
                    .setProductName(l.nombre())
                    .setQuantity((long) l.cantidad())
                    .setUnitCost(l.precioUnitarioCentimos())
                    .build());
        }
        try {
            cliente().v1().paymentIntents().capture(referenciaPago, PaymentIntentCaptureParams.builder()
                            .setAmountToCapture(PasarelaPago.total(lineas))
                            .setAmountDetails(desglose.build())
                            .putMetadata(META_PEDIDO, numeroPedido)
                            .putMetadata(META_INCLUIDOS, incluidos)
                            .build());
        } catch (StripeException e) {
            log.error("Stripe: no se ha podido cobrar {} ({} {}): {}", referenciaPago, e.getStatusCode(), e.getCode(), e.getMessage());
            throw new PasarelaException("No se ha podido completar el cobro. No se ha registrado el pedido; "
                    + "si tu banco muestra una retención, se liberará sin cobrarte.", e);
        }
    }

    @Override
    public void cancelar(String referenciaPago) {
        try {
            cliente().v1().paymentIntents().cancel(referenciaPago);
        } catch (StripeException e) {
            // Si no se puede cancelar ahora, la retención caduca sola (unos 7 días) sin cobrarse
            log.warn("Stripe: no se ha podido liberar la retención {} ({}): {}", referenciaPago, e.getCode(), e.getMessage());
        }
    }

    @Override
    public void caducar(String sesionId) {
        try {
            cliente().v1().checkout().sessions().expire(sesionId);
            log.info("Cobro {} cerrado: se acabó el tiempo para pagar.", sesionId);
        } catch (InvalidRequestException e) {
            // Ya pagado, ya caducado o con el pago en marcha: no hay nada que cerrar
            log.debug("Cobro {} no se cierra ({}): {}", sesionId, e.getCode(), e.getMessage());
        } catch (StripeException e) {
            log.warn("Stripe: no se ha podido cerrar el cobro {} ({}): {}", sesionId, e.getCode(), e.getMessage());
        }
    }

    @Override
    public void anotarPedido(String referenciaPago, String numeroPedido) {
        try {
            cliente().v1().paymentIntents().update(referenciaPago,
                    PaymentIntentUpdateParams.builder().putMetadata(META_PEDIDO, numeroPedido).build());
        } catch (StripeException e) {
            log.warn("Stripe: no se ha podido anotar el pedido {} en el pago {}: {}", numeroPedido, referenciaPago, e.getMessage());
        }
    }
}
