package com.webgdl.mapa;

import com.webgdl.mapa.net.Http;
import com.webgdl.mapa.route.Route;

public final class Errors {
    private Errors() {}
    public static String message(Throwable t) {
        if (t instanceof Route.NoRouteException) return "No se encontró una ruta en auto hasta ese punto";
        if (t instanceof Http.StatusException) {
            int c = ((Http.StatusException) t).code;
            if (c == 429 || c >= 500) return "El servidor está ocupado; intenta de nuevo en un momento";
            if (c == 403) return "El servidor rechazó la petición (403)";
            return "Error del servidor (" + c + ")";
        }
        if (t instanceof javax.net.ssl.SSLException) return "Conexión segura rechazada: revisa la fecha y la hora del estéreo";
        if (t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException
                || t instanceof java.net.NoRouteToHostException) return "Sin conexión a internet";
        if (t instanceof java.net.SocketTimeoutException) return "La conexión es muy lenta o se perdió";
        if (t instanceof OutOfMemoryError) return "Memoria insuficiente";
        if (t instanceof java.io.IOException) return "Sin conexión a internet";
        return "Error inesperado";
    }
}
