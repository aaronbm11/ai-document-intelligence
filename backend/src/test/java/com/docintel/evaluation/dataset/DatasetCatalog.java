package com.docintel.evaluation.dataset;

import java.util.List;
import java.util.Random;

/**
 * Catálogo fijo de datos inventados del generador: empresas, direcciones, personas, productos, servicios,
 * transportistas y formas de pago. Ningún dato sale de documentos reales; los parecidos con empresas o direcciones
 * reales son casuales.
 */
public final class DatasetCatalog {

    /** Dirección impresa en dos líneas: calle y número; código postal y población. Ninguna lleva comas. */
    public record Address(String street, String city) {

        /** Valor en la etiqueta: las dos líneas unidas con {@code ", "}. */
        public String value() {
            return street + ", " + city;
        }

        /** Cita en la etiqueta: las dos líneas unidas con un espacio, como las ve la validación. */
        public String quote() {
            return street + " " + city;
        }
    }

    /** Producto con su unidad y su rango de precio unitario en céntimos. */
    public record Product(String code, String description, String unit, int minCents, int maxCents) {}

    public static final List<String> COMPANIES = List.of(
            "Suministros Levante SL",
            "Talleres Norte SA",
            "Ferretería Albarracín SL",
            "Distribuciones Montejurra SA",
            "Papelería Rocamar SL",
            "Construcciones Valdecañas SL",
            "Electricidad Arganza SL",
            "Maderas del Moncayo SA",
            "Hostelería Peñalara SL",
            "Asesores Gredos SLP",
            "Pinturas Bardenas SL",
            "Climatización Teide SL",
            "Recambios Urbión SA",
            "Comercial Alcudia SL",
            "Envases Somontano SL",
            "Jardinería Cabrera SL",
            "Informática Tormes SL",
            "Alimentación Sobrarbe SA",
            "Imprenta Guadarrama SL",
            "Mudanzas Sanabria SL");

    public static final List<Address> ADDRESSES = List.of(
            new Address("C/ Mayor 12", "46001 Valencia"),
            new Address("Avda. de la Libertad 45", "50014 Zaragoza"),
            new Address("C/ San Bernardo 7", "28015 Madrid"),
            new Address("Pza. del Carmen 3", "37002 Salamanca"),
            new Address("C/ Doctor Fleming 21", "03004 Alicante"),
            new Address("Polígono El Prado nave 14", "06800 Mérida"),
            new Address("C/ Ancha 88", "24003 León"),
            new Address("Ctra. de Logroño km 4", "31013 Pamplona"),
            new Address("C/ Real 150", "15003 A Coruña"),
            new Address("Avda. Andalucía 9", "29007 Málaga"),
            new Address("C/ Pintor Sorolla 33", "12001 Castellón de la Plana"),
            new Address("C/ Fuencarral 64", "28004 Madrid"),
            new Address("Pº de la Castellana 210", "28046 Madrid"),
            new Address("C/ Cervantes 5", "44001 Teruel"),
            new Address("C/ Río Ebro 18", "26001 Logroño"),
            new Address("Avda. de Portugal 72", "10001 Cáceres"));

    public static final List<String> PEOPLE = List.of(
            "Laura Gómez Ruiz", "Javier Peñas Ortega", "Marta Iglesias Soler", "Andrés Núñez Calvo",
            "Lucía Ferrer Montes", "Rubén Castaño Vidal");

    public static final List<String> CARRIERS = List.of(
            "Transportes Ebro SL", "Logística Meseta SA", "Mensajería Duero SL");

    public static final List<String> PAYMENT_METHODS = List.of(
            "Transferencia bancaria", "Domiciliación bancaria", "Pago al contado", "Confirming a 60 días");

    public static final List<Product> PRODUCTS = List.of(
            new Product("TOR-M8", "Tornillo hexagonal M8", "ud", 15, 60),
            new Product("TUE-M8", "Tuerca autoblocante M8", "ud", 8, 30),
            new Product("CAB-25", "Cable flexible 2,5 mm", "m", 60, 140),
            new Product("PIN-BL", "Pintura plástica blanca 15 l", "ud", 3500, 6200),
            new Product("GUA-NI", "Guantes de nitrilo talla L", "caja", 650, 1200),
            new Product("PAP-A4", "Papel A4 80 g", "paquete", 380, 620),
            new Product("TAL-18", "Taladro percutor 18 V", "ud", 8900, 15900),
            new Product("SIL-TR", "Silicona transparente 300 ml", "ud", 320, 690),
            new Product("TAB-PI", "Tablero de pino 200x60", "ud", 1850, 3400),
            new Product("LED-12", "Bombilla LED 12 W", "ud", 190, 450),
            new Product("CIN-AM", "Cinta americana 50 m", "ud", 420, 880),
            new Product("ACE-5W", "Aceite de motor 5W30 5 l", "ud", 2400, 3900),
            new Product("FIL-AI", "Filtro de aire", "ud", 900, 2100),
            new Product("SAC-CE", "Saco de cemento 25 kg", "saco", 450, 790),
            new Product("TUB-PV", "Tubo de PVC 40 mm", "m", 210, 520),
            new Product("CAJ-CA", "Caja de cartón 40x30x30", "ud", 95, 240),
            new Product("ROL-FI", "Rollo de film estirable", "ud", 780, 1450),
            new Product("PAL-EU", "Palé europeo", "ud", 1200, 1900),
            new Product("HAR-TR", "Harina de trigo 25 kg", "saco", 1100, 1700),
            new Product("ACE-OL", "Aceite de oliva 5 l", "garrafa", 2200, 3600));

    public static final List<String> SERVICES = List.of(
            "Asesoramiento fiscal trimestral", "Revisión de contabilidad anual", "Auditoría de procesos internos",
            "Diseño de la campaña de primavera");

    private DatasetCatalog() {}

    static <T> T pick(Random random, List<T> values) {
        return values.get(random.nextInt(values.size()));
    }
}
