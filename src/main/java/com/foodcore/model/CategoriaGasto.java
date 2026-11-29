package com.foodcore.model;

/**
 * Categoría contable/operativa para egresos de caja y Estado de Resultados (P&amp;L) (v4.9.0).
 */
public class CategoriaGasto {

    public static final String CODIGO_ALQUILER = "ALQUILER";
    public static final String CODIGO_LUZ = "LUZ";
    public static final String CODIGO_AGUA = "AGUA";
    public static final String CODIGO_SUELDOS = "SUELDOS";
    public static final String CODIGO_MARKETING = "MARKETING";
    public static final String CODIGO_MANTENIMIENTO = "MANTENIMIENTO";
    public static final String CODIGO_CORTESIA = "CORTESIA";
    public static final String NOMBRE_CORTESIA = "Cortesía";
    public static final String CODIGO_OTROS = "OTROS";

    public enum CategoriaPredefinida {
        ALQUILER(CODIGO_ALQUILER, "Alquiler", "Arrendamiento de local comercial y áreas operativas"),
        LUZ(CODIGO_LUZ, "Pago de Luz", "Consumo eléctrico de salón, cocina y refrigeración"),
        AGUA(CODIGO_AGUA, "Pago de Agua", "Servicio de agua potable y saneamiento"),
        SUELDOS(CODIGO_SUELDOS, "Sueldos", "Pagos administrativos de personal, bonos y adelantos"),
        MARKETING(CODIGO_MARKETING, "Marketing", "Campañas publicitarias, redes y promociones"),
        MANTENIMIENTO(CODIGO_MANTENIMIENTO, "Mantenimiento", "Gas, limpieza, fumigación y reparaciones menores"),
        CORTESIA(CODIGO_CORTESIA, NOMBRE_CORTESIA, "Atenciones, degustaciones y cortesías autorizadas a clientes"),
        OTROS(CODIGO_OTROS, "Otros Gastos Operativos", "Movilidad, caja chica y egresos varios autorizados");

        private final String codigo;
        private final String nombre;
        private final String descripcion;

        CategoriaPredefinida(String codigo, String nombre, String descripcion) {
            this.codigo = codigo;
            this.nombre = nombre;
            this.descripcion = descripcion;
        }

        public String getCodigo() {
            return codigo;
        }

        public String getNombre() {
            return nombre;
        }

        public String getDescripcion() {
            return descripcion;
        }

        public CategoriaGasto toCategoriaGasto(int idCategoriaGasto) {
            return new CategoriaGasto(idCategoriaGasto, codigo, nombre, descripcion, true);
        }
    }

    private int idCategoriaGasto;
    private String codigo;
    private String nombre;
    private String descripcion;
    private boolean activo;

    public CategoriaGasto() {
        this.activo = true;
    }

    public CategoriaGasto(int idCategoriaGasto, String codigo, String nombre, String descripcion, boolean activo) {
        this.idCategoriaGasto = idCategoriaGasto;
        this.codigo = codigo;
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.activo = activo;
    }

    public int getIdCategoriaGasto() {
        return idCategoriaGasto;
    }

    public void setIdCategoriaGasto(int idCategoriaGasto) {
        this.idCategoriaGasto = idCategoriaGasto;
    }

    public String getCodigo() {
        return codigo;
    }

    public void setCodigo(String codigo) {
        this.codigo = codigo;
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public void setDescripcion(String descripcion) {
        this.descripcion = descripcion;
    }

    public boolean isActivo() {
        return activo;
    }

    public void setActivo(boolean activo) {
        this.activo = activo;
    }

    @Override
    public String toString() {
        return nombre != null ? nombre : "";
    }
}
