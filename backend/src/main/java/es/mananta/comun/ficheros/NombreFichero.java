package es.mananta.comun.ficheros;

import java.text.Normalizer;

/** Limpia el nombre que envía el navegador: sin rutas, sin caracteres de control y de longitud acotada. */
final class NombreFichero {

    static final int LONGITUD_MAXIMA = 255;

    private NombreFichero() {
    }

    /** Nombre seguro para guardar y mostrar, o {@code null} si no queda nada utilizable. */
    static String limpiar(String original) {
        if (original == null) {
            return null;
        }
        String nombre = Normalizer.normalize(original, Normalizer.Form.NFC);
        // Algunos navegadores envían la ruta completa (C:\fakepath\…).
        nombre = nombre.substring(Math.max(nombre.lastIndexOf('/'), nombre.lastIndexOf('\\')) + 1);
        StringBuilder limpio = new StringBuilder(nombre.length());
        nombre.codePoints()
                .filter(c -> !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT)
                .forEach(limpio::appendCodePoint);
        nombre = limpio.toString().strip();
        if (nombre.isEmpty() || nombre.equals(".") || nombre.equals("..")) {
            return null;
        }
        if (nombre.length() > LONGITUD_MAXIMA) {
            String extension = DetectorTipo.extension(nombre);
            int corte = LONGITUD_MAXIMA - extension.length() - 1;
            nombre = extension.isEmpty() || corte <= 0
                    ? nombre.substring(0, LONGITUD_MAXIMA)
                    : nombre.substring(0, corte) + "." + extension;
        }
        return nombre;
    }
}
