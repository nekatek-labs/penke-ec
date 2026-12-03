package com.nekateklabs.penke.api.routes;

import com.nekateklabs.penke.api.StampGeometry;
import com.nekateklabs.penke.service.FirmaService.Sello;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FirmarRouteTest {

    @Test
    void lista_de_sellos_se_lee_con_su_escala() {
        List<Sello> s = FirmarRoute.sellos(Map.of("sellos", List.of(
            Map.of("pagina", 1, "stampLeft", 400, "stampBottom", 60, "stampScale", 0.8),
            Map.of("pagina", 2, "stampLeft", 400, "stampBottom", 60, "stampScale", 9))));

        assertEquals(2, s.size());
        assertEquals(new Sello(1, 400, 60, 0.8), s.get(0));
        assertEquals(StampGeometry.MAX_SCALE, s.get(1).scale(), "La escala se limita al rango permitido");
    }

    @Test
    void sin_lista_usa_los_campos_de_un_solo_sello() {
        List<Sello> s = FirmarRoute.sellos(Map.of("pagina", 3, "stampLeft", 10, "stampBottom", 20));
        assertEquals(List.of(new Sello(3, 10, 20, 1.0)), s);
    }

    @Test
    void lista_vacia_equivale_a_un_solo_sello() {
        assertEquals(1, FirmarRoute.sellos(Map.of("sellos", List.of(), "pagina", 2)).size());
    }
}
