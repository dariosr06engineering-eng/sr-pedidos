package com.proyecto.backend.service;

import com.proyecto.backend.pago.PasarelaPago;
import com.proyecto.backend.model.ConfiguracionLocal;
import com.proyecto.backend.repository.ConfiguracionLocalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ajustes del servicio online: pedidos activos/inactivos y tiempo medio de espera. */
@Service
public class ConfiguracionService {

    private final ConfiguracionLocalRepository repo;
    private final HorarioService horario;
    private final PersonalService personal;
    private final PasarelaPago pasarela;

    public ConfiguracionService(ConfiguracionLocalRepository repo, HorarioService horario, PersonalService personal,
                                PasarelaPago pasarela) {
        this.repo = repo;
        this.horario = horario;
        this.personal = personal;
        this.pasarela = pasarela;
    }

    /**
     * ¿Se aceptan pedidos online ahora? Hace falta que el personal no los haya desactivado, que
     * exista una cuenta del panel activa (sin ella nadie vería los pedidos en el local) y que la
     * pasarela de pago esté configurada (sin ella no se puede cobrar).
     */
    @Transactional(readOnly = true)
    public boolean aceptaPedidos(ConfiguracionLocal c) {
        return c.isPedidosOnlineActivos() && personal.hayCuentaActiva() && pasarela.configurada();
    }

    @Transactional(readOnly = true)
    public ConfiguracionLocal obtener() {
        return repo.findById(ConfiguracionLocal.ID)
                .orElseThrow(() -> new IllegalStateException("Falta la fila de configuracion_local (migración V6)"));
    }

    /** Cambia los valores indicados (los null se dejan como están). */
    @Transactional
    public ConfiguracionLocal actualizar(Boolean pedidosOnlineActivos, Integer tiempoEsperaMin) {
        ConfiguracionLocal c = obtener();
        if (pedidosOnlineActivos != null) c.setPedidosOnlineActivos(pedidosOnlineActivos);
        if (tiempoEsperaMin != null) c.setTiempoEsperaMin(tiempoEsperaMin);
        c.setActualizadoEn(horario.ahora().toOffsetDateTime());
        return repo.save(c);
    }
}
