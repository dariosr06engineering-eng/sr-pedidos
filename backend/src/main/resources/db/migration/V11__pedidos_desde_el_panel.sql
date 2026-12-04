-- Pedidos registrados por el personal desde el panel (por teléfono o en el mostrador).
-- Se guardan como PENDIENTE_PAGO y se cobran al entregarlos (efectivo o tarjeta en el local).

-- De dónde viene el pedido: la web (pagado con la pasarela) o el panel
ALTER TABLE pedidos
    ADD COLUMN origen VARCHAR(10) NOT NULL DEFAULT 'ONLINE'
        CHECK (origen IN ('ONLINE', 'TELEFONO', 'LOCAL'));

-- Los pedidos del panel no piden email (solo nombre y, si se quiere, teléfono)
ALTER TABLE pedidos ALTER COLUMN email_contacto DROP NOT NULL;
