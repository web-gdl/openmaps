package com.webgdl.mapa.route;

import com.webgdl.mapa.net.Http;

import java.io.IOException;
import java.util.Locale;

/** Rutas en auto con servidores OSRM públicos (el segundo es respaldo del primero). */
public final class Router {
    private Router() {}
    public static final String[] SERVERS = {
            "https://routing.openstreetmap.de/routed-car/route/v1/driving/",
            "https://router.project-osrm.org/route/v1/driving/",
    };

    public static String url(String base, double lat1, double lon1, double lat2, double lon2) {
        return base + String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", lon1, lat1, lon2, lat2)
                + "?overview=false&geometries=polyline6&steps=true&alternatives=false";
    }

    public static Route route(double lat1, double lon1, double lat2, double lon2) throws IOException {
        IOException last = null;
        for (String base : SERVERS) {
            try {
                return Route.parseOsrm(Http.getText(url(base, lat1, lon1, lat2, lon2), 8 << 20, 15000));
            } catch (Route.NoRouteException e) {
                throw e;
            } catch (Http.StatusException e) {
                if (e.code == 400) throw new Route.NoRouteException("NoRoute");
                last = e;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }
}
