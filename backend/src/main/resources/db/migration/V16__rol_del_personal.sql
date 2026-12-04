-- Rol de cada cuenta del panel:
--   ADMIN      todo (la cuenta de PANEL_USUARIO).
--   SEMIADMIN  todo menos marcar pedidos como entregados (y cobrarlos al entregar) y encender o
--              apagar el servicio de pedidos online (cuenta de PANEL_SEMIADMIN_USUARIO, opcional).
ALTER TABLE personal
    ADD COLUMN rol VARCHAR(20) NOT NULL DEFAULT 'ADMIN',
    ADD CONSTRAINT ck_personal_rol CHECK (rol IN ('ADMIN', 'SEMIADMIN'));
