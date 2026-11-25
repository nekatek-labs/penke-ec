package com.nekateklabs.penke.web;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Ventana deslizante por IP: evita que alguien use el motor como servicio gratis de firma masiva. */
final class Limitador {

    private final int maximo;
    private final long ventanaMs;
    private final Map<String, Deque<Long>> porIp = new ConcurrentHashMap<>();

    Limitador(int maximo, long ventanaMs) {
        this.maximo = maximo;
        this.ventanaMs = ventanaMs;
    }

    boolean permitir(String ip) {
        return permitir(ip, System.currentTimeMillis());
    }

    boolean permitir(String ip, long ahora) {
        if (porIp.size() > 10_000) limpiar(ahora);
        Deque<Long> marcas = porIp.computeIfAbsent(ip, k -> new ArrayDeque<>());
        synchronized (marcas) {
            while (!marcas.isEmpty() && ahora - marcas.peekFirst() > ventanaMs) marcas.pollFirst();
            if (marcas.size() >= maximo) return false;
            marcas.addLast(ahora);
            return true;
        }
    }

    private void limpiar(long ahora) {
        for (Iterator<Map.Entry<String, Deque<Long>>> it = porIp.entrySet().iterator(); it.hasNext(); ) {
            Deque<Long> marcas = it.next().getValue();
            synchronized (marcas) {
                if (marcas.isEmpty() || ahora - marcas.peekLast() > ventanaMs) it.remove();
            }
        }
    }
}
