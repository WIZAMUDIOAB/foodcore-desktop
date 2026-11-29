package com.foodcore.service;

import com.foodcore.dao.ConfiguracionImpresoraDAO;
import com.foodcore.exception.NegocioException;
import com.foodcore.model.ComprobantePago;
import com.foodcore.model.DesgloseFiscal;
import com.foodcore.model.DetallePedido;
import com.foodcore.model.DetalleVenta;
import com.foodcore.model.Pedido;
import com.foodcore.model.Venta;
import com.foodcore.model.enums.Permiso;
import com.foodcore.security.AutorizacionService;
import com.foodcore.security.SesionUsuario;
import com.foodcore.util.ConexionBD;
import com.foodcore.util.FoodCorePaths;
import com.foodcore.util.FormatoPersonalizacionUtil;

import javax.print.Doc;
import javax.print.DocFlavor;
import javax.print.DocPrintJob;
import javax.print.PrintException;
import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.SimpleDoc;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Servicio de formateo e impresión térmica ESC/POS de 80 mm (48 columnas)
 * conforme a SPEC-FOODCORE-v1.0 (§8.6 y §15.1).
 */
public class ImpresoraTermicaService {

    private static final Logger LOGGER = Logger.getLogger(ImpresoraTermicaService.class.getName());
    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x1F\\x7F]");

    public static final int ANCHO_COLUMNAS = 48;
    private static final byte[] ESC_POS_INIT = new byte[]{0x1B, 0x40};
    private static final byte[] ESC_POS_CUT = new byte[]{0x1D, 0x56, 0x41, 0x10};
    private static final byte[] ESC_POS_ABRIR_CAJON = new byte[]{0x1B, 0x70, 0x00, 0x19, (byte) 0xFA};

    /**
     * Devuelve una copia defensiva de los bytes de pulso ESC/POS para abrir el cajón portamonedas.
     */
    public static byte[] getEscPosAbrirCajon() {
        return ESC_POS_ABRIR_CAJON.clone();
    }

    private static final String SEPARADOR_DOBLE = "=".repeat(ANCHO_COLUMNAS);
    private static final String SEPARADOR_SIMPLE = "-".repeat(ANCHO_COLUMNAS);
    private static final DateTimeFormatter FMT_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final Object LOCK_LOG = new Object();
    public static final String IMPRESORA_COCINA_DEFECTO = "Cocina (Predeterminada)";

    /** Resultado de despacho hacia una impresora específica por categoría (v5.2.0). */
    public record DespachoImpresionGrupo(
            String nombreImpresora,
            List<DetallePedido> detalles,
            boolean impresoSpooler
    ) {
        public DespachoImpresionGrupo {
            detalles = detalles != null ? List.copyOf(detalles) : List.of();
        }
    }

    private final AutorizacionService autorizacionService;
    private final Path rutaLogFallback;
    private final ConfiguracionImpresoraDAO configuracionImpresoraDAO;

    public ImpresoraTermicaService() {
        this(new AutorizacionService(), FoodCorePaths.logsDir().resolve("tickets_emitidos.log"), null);
    }

    public ImpresoraTermicaService(AutorizacionService autorizacionService, Path rutaLogFallback) {
        this(autorizacionService, rutaLogFallback, null);
    }

    public ImpresoraTermicaService(AutorizacionService autorizacionService,
                                   Path rutaLogFallback,
                                   ConfiguracionImpresoraDAO configuracionImpresoraDAO) {
        this.autorizacionService = autorizacionService;
        this.rutaLogFallback = rutaLogFallback;
        this.configuracionImpresoraDAO = configuracionImpresoraDAO;
    }

    private ConfiguracionImpresoraDAO obtenerConfigImpresoraDao() {
        if (configuracionImpresoraDAO != null) {
            return configuracionImpresoraDAO;
        }
        return ServiceLoader.load(ConfiguracionImpresoraDAO.class)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "No se encontró implementación SPI para ConfiguracionImpresoraDAO."));
    }

    /**
     * Genera las líneas de texto exactamente ajustadas a 48 columnas (§8.6).
     * Ninguna línea devuelta excede {@link #ANCHO_COLUMNAS} caracteres.
     */
    public List<String> formatearLineasTicket(Venta venta,
                                              List<DetalleVenta> detalles,
                                              ComprobantePago comprobante,
                                              boolean esReimpresion) throws NegocioException {
        if (venta == null) {
            throw new NegocioException("Los datos de la venta son obligatorios para emitir el ticket.");
        }
        if (detalles == null || detalles.isEmpty()) {
            throw new NegocioException("El ticket debe contener al menos un ítem de detalle.");
        }

        DesgloseFiscal desglose = DesgloseFiscal.desdeTotalConImpuestos(venta.getTotal());
        List<String> lineas = new ArrayList<>();

        lineas.add(SEPARADOR_DOBLE);
        lineas.add(centrar("FOODCORE ERP - FAST FOOD S.A.C."));
        lineas.add(centrar("COMPROBANTE INTERNO NO FISCAL"));
        if (esReimpresion) {
            lineas.add(centrar("*** REIMPRESION AUTORIZADA ***"));
            lineas.add(centrar("*** REIMPRESIÓN / DUPLICADO ***"));
        }
        lineas.add(SEPARADOR_SIMPLE);

        String tipoDoc = (comprobante != null && comprobante.getTipoComprobante() != null)
            ? sanitizarTextoEscPos(comprobante.getTipoComprobante()) : "TICKET";
        String serieCorr = (comprobante != null && comprobante.getSerie() != null && comprobante.getCorrelativo() != null)
            ? sanitizarTextoEscPos(comprobante.getSerie()) + "-" + sanitizarTextoEscPos(comprobante.getCorrelativo())
            : String.format(Locale.US, "T001-%08d", venta.getIdVenta());

        LocalDateTime fechaTicket = venta.getFechaHora() != null ? venta.getFechaHora() : LocalDateTime.now(ZONA_LIMA);
        lineas.add(ajustarLinea(tipoDoc + ": " + serieCorr));
        lineas.add(ajustarLinea("FECHA : " + fechaTicket.format(FMT_FECHA)));
        if (comprobante != null && comprobante.getNombreCliente() != null) {
            lineas.add(ajustarLinea("CLIENTE: " + sanitizarTextoEscPos(comprobante.getNombreCliente())));
        }
        if (comprobante != null && comprobante.getDocumentoCliente() != null) {
            lineas.add(ajustarLinea("DOC ID : " + sanitizarTextoEscPos(comprobante.getDocumentoCliente())));
        }
        String medioPago = venta.getMetodoPago() != null ? sanitizarTextoEscPos(venta.getMetodoPago()) : "EFECTIVO";
        lineas.add(ajustarLinea("PAGO   : " + medioPago));
        lineas.add(SEPARADOR_SIMPLE);

        // Encabezado de columnas (48 chars: 5 + 1 + 30 + 1 + 11 = 48)
        lineas.add(alinearColumnas("CANT", "DESCRIPCION", "IMPORTE"));
        lineas.add(SEPARADOR_SIMPLE);

        for (DetalleVenta det : detalles) {
            String cantStr = String.format(Locale.US, "%3dx", det.getCantidad());
            String baseDesc = det.getNombreProducto() != null
                ? sanitizarTextoEscPos(det.getNombreProducto()) : ("ITEM #" + det.getIdProducto());
            String descConVar = (det.getNombreVariante() != null && !det.getNombreVariante().isBlank())
                ? baseDesc + " (" + sanitizarTextoEscPos(det.getNombreVariante().trim()) + ")"
                : baseDesc;
            String subtotalStr = String.format(Locale.US, "S/ %8s",
                DesgloseFiscal.normalizarMoneda(det.getSubtotal()).toPlainString());
            lineas.add(alinearColumnas(cantStr, descConVar, subtotalStr));
            String mods = sanitizarTextoEscPos(FormatoPersonalizacionUtil.normalizarModificadoresDetalle(
                det.getModificadoresSeleccionados(), det.getModificadoresTexto()));
            if (!mods.isEmpty()) {
                agregarLineasEnvolventes(lineas, "     + " + mods, "       ");
            }
        }

        lineas.add(SEPARADOR_SIMPLE);
        if (venta.getDescuento() != null && venta.getDescuento().compareTo(BigDecimal.ZERO) > 0) {
            lineas.add(alinearEtiquetaMonto("DESCUENTO:",
                    "-S/ " + DesgloseFiscal.normalizarMoneda(venta.getDescuento()).toPlainString()));
        }
        if (venta.getDescuentoPuntos() != null && venta.getDescuentoPuntos().compareTo(BigDecimal.ZERO) > 0) {
            lineas.add(alinearEtiquetaMonto("DESC. PUNTOS:",
                    "-S/ " + DesgloseFiscal.normalizarMoneda(venta.getDescuentoPuntos()).toPlainString()));
        }
        lineas.add(alinearEtiquetaMonto("OP. GRAVADA (SUBTOTAL):", "S/ " + desglose.getSubtotalGravado().toPlainString()));
        lineas.add(alinearEtiquetaMonto("I.G.V. (18%):", "S/ " + desglose.getIgv().toPlainString()));
        lineas.add(SEPARADOR_DOBLE);
        lineas.add(alinearEtiquetaMonto("TOTAL A PAGAR:", "S/ " + desglose.getTotal().toPlainString()));
        lineas.add(SEPARADOR_DOBLE);
        lineas.add(centrar("GRACIAS POR SU PREFERENCIA"));

        return lineas;
    }

    /**
     * Elimina caracteres de control ASCII ({@code 0x00-0x1F}, {@code 0x7F}) para prevenir inyección
     * de comandos ESC/POS (como apertura no autorizada de cajón monedero {@code 0x1B 0x70}).
     */
    public static String sanitizarTextoEscPos(String texto) {
        if (texto == null || texto.isEmpty()) {
            return "";
        }
        return CONTROL_CHARS.matcher(texto).replaceAll("");
    }

    /**
     * Construye el payload binario ESC/POS completo incluyendo secuencia de inicialización
     * ({@code 0x1B 0x40}), cuerpo codificado en CP850 (o degradado a ASCII) y comando de corte
     * ({@code 0x1D 0x56 0x41 0x10}) según §8.6.
     */
    public byte[] generarBytesEscPos(List<String> lineas, boolean forzarDegradacionAscii) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            baos.write(ESC_POS_INIT);

            Charset charset = obtenerCharsetImpresion(forzarDegradacionAscii);
            for (String linea : lineas) {
                String sinControl = sanitizarTextoEscPos(linea);
                String procesada = (forzarDegradacionAscii || charset.equals(StandardCharsets.US_ASCII))
                    ? degradarAAscii(sinControl)
                    : sinControl;
                String truncada = ajustarLinea(procesada);
                baos.write((truncada + "\n").getBytes(charset));
            }
            baos.write("\n\n".getBytes(StandardCharsets.US_ASCII));
            baos.write(ESC_POS_CUT);
            return baos.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Error construyendo flujo ESC/POS.", ex);
        }
    }

    /**
     * Valida permiso de reimpresión si aplica e imprime en la impresora predeterminada,
     * o escribe en {@code logs/tickets_emitidos.log} si no hay impresora física conectada (§8.6).
     *
     * @return {@code true} si se envió al spooler físico, {@code false} si se derivó al log de respaldo.
     */
    public boolean emitirTicket(Venta venta,
                                List<DetalleVenta> detalles,
                                ComprobantePago comprobante,
                                boolean esReimpresion,
                                SesionUsuario sesion) throws NegocioException {
        if (esReimpresion) {
            autorizacionService.exigir(sesion, Permiso.TICKET_REIMPRIMIR);
        }

        List<String> lineas = formatearLineasTicket(venta, detalles, comprobante, esReimpresion);
        byte[] payload = generarBytesEscPos(lineas, false);

        PrintService printService = PrintServiceLookup.lookupDefaultPrintService();
        if (printService != null) {
            try {
                DocPrintJob job = printService.createPrintJob();
                Doc doc = new SimpleDoc(payload, DocFlavor.BYTE_ARRAY.AUTOSENSE, null);
                job.print(doc, null);
                return true;
            } catch (PrintException pe) {
                LOGGER.log(Level.WARNING, "AlertaImpresora: Fallo en spooler físico. Derivando a archivo de respaldo.", pe);
            }
        } else {
            LOGGER.warning("AlertaImpresora: No se detectó impresora térmica predeterminada. Derivando a archivo de respaldo.");
        }

        escribirFallbackEnLog(lineas);
        return false;
    }

    public void escribirFallbackEnLog(List<String> lineas) {
        escribirFallbackEnLogConEstado(lineas);
    }

    private boolean escribirFallbackEnLogConEstado(List<String> lineas) {
        synchronized (LOCK_LOG) {
            try {
                Path parent = rutaLogFallback.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                String contenido = String.join(System.lineSeparator(), lineas)
                    + System.lineSeparator() + System.lineSeparator();
                Files.writeString(
                    rutaLogFallback,
                    contenido,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
                );
                return true;
            } catch (IOException ioEx) {
                LOGGER.log(Level.SEVERE, "Error escribiendo respaldo de ticket en " + rutaLogFallback, ioEx);
                return false;
            }
        }
    }

    /**
     * Degrada tildes y eñes a ASCII puro para impresoras sin soporte CP850 (§8.6).
     */
    public static String degradarAAscii(String texto) {
        if (texto == null) {
            return "";
        }
        String reemplazado = texto
            .replace('\u00f1', 'n')
            .replace('\u00d1', 'N');
        String normalizado = Normalizer.normalize(reemplazado, Normalizer.Form.NFD);
        return normalizado.replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
    }

    private Charset obtenerCharsetImpresion(boolean forzarAscii) {
        if (forzarAscii) {
            return StandardCharsets.US_ASCII;
        }
        try {
            return Charset.forName("CP850");
        } catch (Exception ex) {
            LOGGER.warning("Charset CP850 no soportado en esta JVM; degradando a US-ASCII.");
            return StandardCharsets.US_ASCII;
        }
    }

    public static String centrar(String texto) {
        String limpio = texto == null ? "" : texto.trim();
        if (limpio.length() >= ANCHO_COLUMNAS) {
            return limpio.substring(0, ANCHO_COLUMNAS);
        }
        int espaciosIzq = (ANCHO_COLUMNAS - limpio.length()) / 2;
        int espaciosDer = ANCHO_COLUMNAS - limpio.length() - espaciosIzq;
        return " ".repeat(espaciosIzq) + limpio + " ".repeat(espaciosDer);
    }

    public static String ajustarLinea(String texto) {
        String limpio = texto == null ? "" : texto;
        if (limpio.length() > ANCHO_COLUMNAS) {
            return limpio.substring(0, ANCHO_COLUMNAS);
        }
        return String.format("%-" + ANCHO_COLUMNAS + "s", limpio);
    }

    public static String alinearColumnas(String colCant, String colDesc, String colImporte) {
        String c = colCant == null ? "" : colCant;
        String d = colDesc == null ? "" : colDesc;
        String i = colImporte == null ? "" : colImporte;

        String cantFija = c.length() > 5 ? c.substring(0, 5) : String.format("%-5s", c);
        String impFijo = i.length() > 11 ? i.substring(0, 11) : String.format("%11s", i);
        int anchoDesc = ANCHO_COLUMNAS - 5 - 1 - 1 - 11; // 30 caracteres
        String descFija = d.length() > anchoDesc ? d.substring(0, anchoDesc) : String.format("%-" + anchoDesc + "s", d);

        return cantFija + " " + descFija + " " + impFijo;
    }

    public static String alinearEtiquetaMonto(String etiqueta, String monto) {
        String etq = etiqueta == null ? "" : etiqueta;
        String mnt = monto == null ? "" : monto;
        int espacioDisponibleEtq = ANCHO_COLUMNAS - mnt.length() - 1;
        if (espacioDisponibleEtq < 1) {
            return ajustarLinea(etq + " " + mnt);
        }
        String etqFija = etq.length() > espacioDisponibleEtq
            ? etq.substring(0, espacioDisponibleEtq)
            : String.format("%" + espacioDisponibleEtq + "s", etq);
        return etqFija + " " + mnt;
    }

    /**
     * Envía pulso eléctrico ESC/POS al cajón monedero al cobrar en EFECTIVO (§4.1 SPEC-FOODCORE-v1.3).
     */
    public static boolean emitirPulsoAperturaCajon(String nombreImpresora) {
        try {
            javax.print.PrintService servicio = null;
            if (nombreImpresora != null && !nombreImpresora.isBlank()) {
                for (javax.print.PrintService ps : javax.print.PrintServiceLookup.lookupPrintServices(null, null)) {
                    if (ps.getName().equalsIgnoreCase(nombreImpresora.trim())) {
                        servicio = ps;
                        break;
                    }
                }
            }
            if (servicio == null) {
                servicio = javax.print.PrintServiceLookup.lookupDefaultPrintService();
            }
            if (servicio != null) {
                javax.print.DocPrintJob job = servicio.createPrintJob();
                javax.print.Doc doc = new javax.print.SimpleDoc(ESC_POS_ABRIR_CAJON, javax.print.DocFlavor.BYTE_ARRAY.AUTOSENSE, null);
                job.print(doc, null);
                LOGGER.info("Pulso de apertura de cajón monedero enviado a impresora: " + servicio.getName());
                return true;
            }
        } catch (Exception ex) {
            LOGGER.log(Level.WARNING, "No se pudo enviar pulso físico de cajón (entorno sin hardware conectado).", ex);
        }
        return false;
    }

    /**
     * Formatea las líneas del ticket de pre-cuenta de consumo (§8 SPEC Sub-Fase 4C).
     */
    public List<String> formatearLineasPreCuenta(Pedido pedido, List<DetallePedido> detalles) throws NegocioException {
        return formatearLineasPreCuenta(pedido, detalles, BigDecimal.ZERO, List.of());
    }

    /**
     * Formatea las líneas del ticket de pre-cuenta incluyendo descuentos de promociones activas.
     */
    public List<String> formatearLineasPreCuenta(
            Pedido pedido,
            List<DetallePedido> detalles,
            BigDecimal descuentoPromociones,
            List<String> promocionesAplicadas) throws NegocioException {
        if (pedido == null) {
            throw new NegocioException("Los datos del pedido son obligatorios para emitir la pre-cuenta.");
        }
        if (detalles == null || detalles.isEmpty()) {
            throw new NegocioException("La pre-cuenta debe contener al menos un ítem.");
        }

        BigDecimal totalNeto = pedido.getTotal() != null
                ? pedido.getTotal().setScale(2, java.math.RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal descAplicado = descuentoPromociones != null && descuentoPromociones.compareTo(BigDecimal.ZERO) > 0
                ? descuentoPromociones.setScale(2, java.math.RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP);
        DesgloseFiscal desglose = DesgloseFiscal.desdeTotalConImpuestos(totalNeto);
        List<String> lineas = new ArrayList<>();

        lineas.add(SEPARADOR_DOBLE);
        lineas.add(centrar("FOODCORE RESTOBAR"));
        lineas.add(centrar("PRE-CUENTA DE CONSUMO"));
        lineas.add(centrar("*** NO ES COMPROBANTE DE PAGO ***"));
        lineas.add(SEPARADOR_SIMPLE);

        String mesaStr = pedido.getNumeroMesa() != null ? sanitizarTextoEscPos(pedido.getNumeroMesa()) : "01";
        LocalDateTime fechaPed = pedido.getFechaHora() != null ? pedido.getFechaHora() : LocalDateTime.now(ZONA_LIMA);
        lineas.add(ajustarLinea("MESA   : " + mesaStr));
        lineas.add(ajustarLinea("PEDIDO : #" + pedido.getIdPedido()));
        lineas.add(ajustarLinea("FECHA  : " + fechaPed.format(FMT_FECHA)));
        if (pedido.getClienteNombre() != null && !pedido.getClienteNombre().isBlank()) {
            lineas.add(ajustarLinea("CLIENTE: " + sanitizarTextoEscPos(pedido.getClienteNombre())));
        }
        lineas.add(SEPARADOR_SIMPLE);

        lineas.add(alinearColumnas("CANT", "DESCRIPCION", "TOTAL"));
        lineas.add(SEPARADOR_SIMPLE);

        for (DetallePedido item : detalles) {
            String baseNom = item.getNombreProducto() != null
                ? sanitizarTextoEscPos(item.getNombreProducto()) : "Plato #" + item.getIdProducto();
            String nomVar = (item.getNombreVariante() != null && !item.getNombreVariante().isBlank())
                ? baseNom + " (" + sanitizarTextoEscPos(item.getNombreVariante().trim()) + ")"
                : baseNom;
            String totalFmt = String.format(Locale.US, "S/ %.2f", item.getSubtotal());
            lineas.add(alinearColumnas(String.valueOf(item.getCantidad()), nomVar, totalFmt));
            String mods = sanitizarTextoEscPos(FormatoPersonalizacionUtil.normalizarModificadoresDetalle(
                item.getModificadoresSeleccionados(), item.getModificadoresTexto()));
            if (!mods.isEmpty()) {
                agregarLineasEnvolventes(lineas, "  + " + mods, "    ");
            }
            if (item.getNotasPreparacion() != null && !item.getNotasPreparacion().isBlank()) {
                agregarLineasEnvolventes(lineas, " * Nota: " + sanitizarTextoEscPos(item.getNotasPreparacion()), "   ");
            }
        }

        lineas.add(SEPARADOR_SIMPLE);
        if (descAplicado.compareTo(BigDecimal.ZERO) > 0) {
            lineas.add(alinearEtiquetaMonto("DESC. PROMOCIONES:", "-S/ " + descAplicado));
            if (promocionesAplicadas != null) {
                for (String promo : promocionesAplicadas) {
                    if (promo != null && !promo.isBlank()) {
                        agregarLineasEnvolventes(lineas, " * " + sanitizarTextoEscPos(promo), "   ");
                    }
                }
            }
        }
        lineas.add(alinearEtiquetaMonto("OP. GRAVADA :", "S/ " + desglose.getSubtotalGravado().setScale(2, java.math.RoundingMode.HALF_UP)));
        lineas.add(alinearEtiquetaMonto("I.G.V. (18%):", "S/ " + desglose.getIgv().setScale(2, java.math.RoundingMode.HALF_UP)));
        lineas.add(SEPARADOR_DOBLE);
        lineas.add(alinearEtiquetaMonto("TOTAL ESTIMADO:", "S/ " + totalNeto));
        lineas.add(SEPARADOR_DOBLE);
        lineas.add(centrar("Solicite su Boleta o Factura"));
        lineas.add(centrar("al momento de pagar en caja"));
        lineas.add(centrar("¡Muchas gracias por su visita!"));
        return lineas;
    }

    /**
     * Formatea el ticket térmico de comanda para cocina/bar (48 columnas),
     * imprimiendo explícitamente tamaño/variante y extras (ej. {@code 1x Hamburguesa + Tocino + Extra Queso}).
     */
    public List<String> formatearLineasComandaCocina(Pedido pedido, List<DetallePedido> detalles) throws NegocioException {
        if (pedido == null) {
            throw new NegocioException("Los datos del pedido son obligatorios para imprimir la comanda de cocina.");
        }
        if (detalles == null || detalles.isEmpty()) {
            throw new NegocioException("La comanda de cocina debe contener al menos un ítem.");
        }

        List<String> lineas = new ArrayList<>();
        lineas.add(SEPARADOR_DOBLE);
        lineas.add(centrar("COMANDA DE COCINA (KDS)"));
        lineas.add(SEPARADOR_SIMPLE);
        String mesaStr = pedido.getNumeroMesa() != null ? sanitizarTextoEscPos(pedido.getNumeroMesa()) : "01";
        LocalDateTime fechaPed = pedido.getFechaHora() != null ? pedido.getFechaHora() : LocalDateTime.now(ZONA_LIMA);
        lineas.add(ajustarLinea("MESA / CANAL : " + mesaStr));
        lineas.add(ajustarLinea("PEDIDO       : #" + pedido.getIdPedido()));
        lineas.add(ajustarLinea("FECHA        : " + fechaPed.format(FMT_FECHA)));
        lineas.add(SEPARADOR_SIMPLE);

        for (DetallePedido item : detalles) {
            String descCocina = sanitizarTextoEscPos(FormatoPersonalizacionUtil.formatearDescripcionItem(item));
            agregarLineasEnvolventes(lineas, item.getCantidad() + "x " + descCocina, "   ");
            List<String> componentesCombo = FormatoPersonalizacionUtil.extraerLineasDesgloseCombo(
                    item.getComboComponentesTexto(), item.getCantidad());
            for (String comp : componentesCombo) {
                agregarLineasEnvolventes(lineas, "   - " + sanitizarTextoEscPos(comp), "     ");
            }
            if (item.getNotasPreparacion() != null && !item.getNotasPreparacion().isBlank()) {
                agregarLineasEnvolventes(lineas, " * Nota: " + sanitizarTextoEscPos(item.getNotasPreparacion().trim()), "   ");
            }
        }

        lineas.add(SEPARADOR_DOBLE);
        return lineas;
    }

    /** Lista las impresoras instaladas en el sistema operativo (Windows / CUPS). */
    public static List<String> listarImpresorasWindows() {
        Set<String> nombres = new LinkedHashSet<>();
        PrintService[] servicios = PrintServiceLookup.lookupPrintServices(null, null);
        if (servicios != null) {
            for (PrintService ps : servicios) {
                if (ps != null && ps.getName() != null && !ps.getName().isBlank()) {
                    nombres.add(ps.getName().trim());
                }
            }
        }
        return List.copyOf(nombres);
    }

    /** Resuelve un {@link PrintService} por nombre exacto o parcial (o predeterminado si aplica). */
    public static PrintService resolverPrintServicePorNombre(String nombreImpresora) {
        if (nombreImpresora == null || nombreImpresora.isBlank()
                || "PREDETERMINADA".equalsIgnoreCase(nombreImpresora.trim())
                || "DEFAULT".equalsIgnoreCase(nombreImpresora.trim())
                || IMPRESORA_COCINA_DEFECTO.equalsIgnoreCase(nombreImpresora.trim())) {
            return PrintServiceLookup.lookupDefaultPrintService();
        }
        String buscado = nombreImpresora.trim();
        PrintService[] servicios = PrintServiceLookup.lookupPrintServices(null, null);
        if (servicios == null) {
            return null;
        }
        for (PrintService ps : servicios) {
            if (ps != null && ps.getName() != null && ps.getName().trim().equalsIgnoreCase(buscado)) {
                return ps;
            }
        }
        String buscadoLower = buscado.toLowerCase(Locale.ROOT);
        for (PrintService ps : servicios) {
            if (ps != null && ps.getName() != null
                    && ps.getName().toLowerCase(Locale.ROOT).contains(buscadoLower)) {
                return ps;
            }
        }
        return null;
    }

    /** Agrupa los ítems de una comanda según la impresora asignada a la categoría de cada producto. */
    public Map<String, List<DetallePedido>> agruparComandaPorImpresora(
            List<DetallePedido> detalles,
            Map<Integer, Integer> productoACategoria,
            Map<Integer, String> categoriaAImpresora,
            String impresoraPorDefecto) {
        Map<String, List<DetallePedido>> grupos = new LinkedHashMap<>();
        if (detalles == null || detalles.isEmpty()) {
            return grupos;
        }
        String fallbackNombre = (impresoraPorDefecto != null && !impresoraPorDefecto.isBlank())
                ? impresoraPorDefecto.trim() : IMPRESORA_COCINA_DEFECTO;

        for (DetallePedido detalle : detalles) {
            if (detalle == null) {
                continue;
            }
            Integer idCategoria = productoACategoria != null ? productoACategoria.get(detalle.getIdProducto()) : null;
            String nombreImpresora = (idCategoria != null && categoriaAImpresora != null)
                    ? categoriaAImpresora.get(idCategoria) : null;
            String destino = (nombreImpresora != null && !nombreImpresora.isBlank())
                    ? nombreImpresora.trim() : fallbackNombre;
            grupos.computeIfAbsent(destino, k -> new ArrayList<>()).add(detalle);
        }
        return grupos;
    }

    /** Enruta e imprime en paralelo la comanda separada por impresora configurada por categoría (v5.2.0). */
    public List<DespachoImpresionGrupo> imprimirComandaPorCategorias(Pedido pedido, List<DetallePedido> detalles) {
        Map<Integer, Integer> prodCat = Map.of();
        Map<Integer, String> catImp = Map.of();
        try (Connection conn = ConexionBD.getConnection()) {
            ConfiguracionImpresoraDAO dao = obtenerConfigImpresoraDao();
            prodCat = dao.obtenerMapaProductoACategoria(conn);
            catImp = dao.obtenerMapaCategoriaAImpresora(conn);
        } catch (SQLException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "No se pudo consultar ruteo de impresoras; usando impresora predeterminada.", ex);
        }
        return imprimirComandaPorCategorias(pedido, detalles, prodCat, catImp);
    }

    /** Variante conectada a una transacción existente para ruteo de comandas por categoría. */
    public List<DespachoImpresionGrupo> imprimirComandaPorCategorias(
            Connection conn, Pedido pedido, List<DetallePedido> detalles) throws SQLException {
        ConfiguracionImpresoraDAO dao = obtenerConfigImpresoraDao();
        return imprimirComandaPorCategorias(
                pedido,
                detalles,
                dao.obtenerMapaProductoACategoria(conn),
                dao.obtenerMapaCategoriaAImpresora(conn)
        );
    }

    /** Variante pura / testeable que agrupa e imprime simultáneamente por mapa de categoría a impresora. */
    public List<DespachoImpresionGrupo> imprimirComandaPorCategorias(
            Pedido pedido,
            List<DetallePedido> detalles,
            Map<Integer, Integer> productoACategoria,
            Map<Integer, String> categoriaAImpresora) {
        if (pedido == null || detalles == null || detalles.isEmpty()) {
            return List.of();
        }
        Map<String, List<DetallePedido>> agrupado = agruparComandaPorImpresora(
                detalles, productoACategoria, categoriaAImpresora, IMPRESORA_COCINA_DEFECTO);
        if (agrupado.isEmpty()) {
            return List.of();
        }

        List<CompletableFuture<DespachoImpresionGrupo>> futuros = new ArrayList<>();
        for (Map.Entry<String, List<DetallePedido>> entry : agrupado.entrySet()) {
            String nombreImp = entry.getKey();
            List<DetallePedido> subLista = List.copyOf(entry.getValue());
            futuros.add(CompletableFuture.supplyAsync(() -> {
                boolean spooled = despacharComandaEnImpresora(pedido, subLista, nombreImp);
                return new DespachoImpresionGrupo(nombreImp, subLista, spooled);
            }));
        }
        return futuros.stream().map(CompletableFuture::join).toList();
    }

    private boolean despacharComandaEnImpresora(Pedido pedido, List<DetallePedido> detalles, String nombreImpresora) {
        try {
            List<String> lineas = formatearLineasComandaCocina(pedido, detalles);
            List<String> lineasConDestino = new ArrayList<>(lineas.size() + 1);
            String impTag = (nombreImpresora != null && !nombreImpresora.isBlank())
                    ? sanitizarTextoEscPos(nombreImpresora.trim()) : IMPRESORA_COCINA_DEFECTO;
            lineasConDestino.add(ajustarLinea("[IMPRESORA: " + impTag + "]"));
            lineasConDestino.addAll(lineas);
            boolean logEscrito = escribirFallbackEnLogConEstado(lineasConDestino);

            if (nombreImpresora != null && !nombreImpresora.isBlank()) {
                try {
                    byte[] bytesEscPos = generarBytesEscPos(lineas, true);
                    PrintService printService = resolverPrintServicePorNombre(nombreImpresora);
                    if (printService != null) {
                        DocPrintJob job = printService.createPrintJob();
                        Doc doc = new SimpleDoc(bytesEscPos, DocFlavor.BYTE_ARRAY.AUTOSENSE, null);
                        job.print(doc, null);
                        return true;
                    }
                    LOGGER.warning("No se encontró impresora física '" + nombreImpresora + "' en spooler.");
                } catch (PrintException | RuntimeException pe) {
                    LOGGER.log(Level.WARNING, "No se pudo enviar comanda a impresora '" + nombreImpresora + "'", pe);
                }
                return false;
            }
            return logEscrito;
        } catch (NegocioException | RuntimeException ex) {
            LOGGER.log(Level.WARNING, "Error al emitir ticket de comanda para impresora '" + nombreImpresora + "'", ex);
            return false;
        }
    }

    public boolean imprimirComandaCocina(Pedido pedido, List<DetallePedido> detalles, String nombreImpresora) {
        return despacharComandaEnImpresora(pedido, detalles, nombreImpresora);
    }

    private static void agregarLineasEnvolventes(List<String> destino, String texto, String prefijoContinuacion) {
        String restante = texto != null ? texto.stripTrailing() : "";
        boolean primera = true;
        while (!restante.isEmpty()) {
            String lineaBase = primera ? restante : prefijoContinuacion + restante.stripLeading();
            if (lineaBase.length() <= ANCHO_COLUMNAS) {
                destino.add(ajustarLinea(lineaBase));
                break;
            }
            int corte = lineaBase.lastIndexOf(' ', ANCHO_COLUMNAS);
            if (corte <= (primera ? 0 : prefijoContinuacion.length())) {
                corte = ANCHO_COLUMNAS;
            }
            destino.add(ajustarLinea(lineaBase.substring(0, corte)));
            restante = lineaBase.substring(corte).stripLeading();
            primera = false;
        }
    }

    public boolean imprimirPreCuenta(Pedido pedido, List<DetallePedido> detalles, String nombreImpresora) {
        return imprimirPreCuenta(pedido, detalles, nombreImpresora, BigDecimal.ZERO, List.of());
    }

    public boolean imprimirPreCuenta(
            Pedido pedido,
            List<DetallePedido> detalles,
            String nombreImpresora,
            BigDecimal descuentoPromociones,
            List<String> promocionesAplicadas) {
        try {
            List<String> lineas = formatearLineasPreCuenta(
                    pedido, detalles, descuentoPromociones, promocionesAplicadas);
            boolean logEscrito = escribirFallbackEnLogConEstado(lineas);
            if (nombreImpresora != null && !nombreImpresora.isBlank()) {
                try {
                    byte[] bytesEscPos = generarBytesEscPos(lineas, true);
                    PrintService printService = resolverPrintServicePorNombre(nombreImpresora);
                    if (printService != null) {
                        DocPrintJob job = printService.createPrintJob();
                        Doc doc = new SimpleDoc(bytesEscPos, DocFlavor.BYTE_ARRAY.AUTOSENSE, null);
                        job.print(doc, null);
                        return true;
                    }
                    LOGGER.warning("No se encontró impresora física '" + nombreImpresora + "' para pre-cuenta.");
                } catch (Exception pe) {
                    LOGGER.log(Level.WARNING, "No se pudo enviar pre-cuenta al spooler físico", pe);
                }
                return false;
            }
            return logEscrito;
        } catch (Exception ex) {
            LOGGER.log(Level.WARNING, "Error al emitir pre-cuenta", ex);
            return false;
        }
    }
}
