package com.proyecto.backend.service;

import com.proyecto.backend.dto.CartaResponse;
import com.proyecto.backend.dto.CartaResponse.CategoriaDto;
import com.proyecto.backend.dto.CartaResponse.ExtraDto;
import com.proyecto.backend.dto.CartaResponse.ProductoDto;
import com.proyecto.backend.model.ConfiguracionLocal;
import com.proyecto.backend.model.Producto;
import com.proyecto.backend.model.ProductoNoIncluido.Motivo;
import com.proyecto.backend.repository.CategoriaRepository;
import com.proyecto.backend.repository.ExtraRepository;
import com.proyecto.backend.repository.ProductoRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class CartaService {

    private final CategoriaRepository categorias;
    private final ProductoRepository productos;
    private final ExtraRepository extras;
    private final HorarioService horario;
    private final ConfiguracionService configuracion;

    private final int tiempoPagoMin;

    public CartaService(CategoriaRepository categorias, ProductoRepository productos,
                        ExtraRepository extras, HorarioService horario, ConfiguracionService configuracion,
                        @org.springframework.beans.factory.annotation.Value("${app.pago.tiempo-maximo-minutos:5}") int tiempoPagoMin) {
        this.tiempoPagoMin = tiempoPagoMin;
        this.categorias = categorias;
        this.productos = productos;
        this.extras = extras;
        this.horario = horario;
        this.configuracion = configuracion;
    }

    @Transactional(readOnly = true)
    public CartaResponse cartaActual() {
        // Dos consultas en total: categorías activas y todos los productos (sin N+1)
        // Dentro de cada sección, por orden alfabético (ignorando una fracción inicial: «½ Ración…»)
        Map<Integer, List<Producto>> porCategoria = productos.findAll(Sort.by("id")).stream()
                .sorted(OrdenProductos.EN_SECCION)
                .collect(Collectors.groupingBy(p -> p.getCategoria().getId()));

        List<CategoriaDto> cats = categorias.findByActivaTrueOrderByOrdenAscIdAsc().stream()
                .map(c -> new CategoriaDto(c.getId(), c.getNombre(), c.getEmoji(), c.getNota(), c.getDetalle(),
                        c.isSoloNoche(), !horario.enHorario(c) && horario.abiertaFueraDeHorario(c),
                        c.getFranja() == null ? null : c.getFranja().name(), horario.horarioTexto(c.getFranja()),
                        horario.enHorario(c),
                        porCategoria.getOrDefault(c.getId(), List.of()).stream().map(this::aDto).toList()))
                .toList();

        List<ExtraDto> ex = extras.findByDisponibleTrueOrderByOrdenAscIdAsc().stream()
                .map(e -> new ExtraDto(e.getNombre(), e.getPrecio()))
                .toList();

        ConfiguracionLocal config = configuracion.obtener();
        return new CartaResponse(horario.getNocheDesde().toString(), horario.getNocheHasta().toString(),
                horario.diasNocheCorto(), horario.horarioNocheTexto(),
                horario.esNoche(), configuracion.aceptaPedidos(config), config.getTiempoEsperaMin(), tiempoPagoMin, cats, ex);
    }

    private ProductoDto aDto(Producto p) {
        Motivo motivo = horario.motivoNoDisponible(p);
        return new ProductoDto(p.getId(), p.getNombre(), p.getDescripcion(), p.getIncluyeLista(),
                p.getPrecioUnitario(), p.getEmoji(), motivo == null, motivo == null ? null : motivo.name(),
                p.getAlergenos(), p.isAlergenosConfirmados(), p.getIngredientesAgotados());
    }
}
