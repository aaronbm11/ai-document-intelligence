package com.docintel.evaluation.dataset;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Formatos españoles con los que se imprimen importes, cantidades y fechas. */
final class Formats {

    private static final List<String> MONTHS = List.of("enero", "febrero", "marzo", "abril", "mayo", "junio",
            "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre");

    private Formats() {}

    /** Importe con dos decimales, coma decimal y punto de miles: {@code 12.345,67}. */
    static String money(BigDecimal amount) {
        String plain = amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
        boolean negative = plain.startsWith("-");
        if (negative) {
            plain = plain.substring(1);
        }
        String integer = plain.substring(0, plain.indexOf('.'));
        String decimals = plain.substring(plain.indexOf('.') + 1);
        StringBuilder grouped = new StringBuilder();
        for (int i = 0; i < integer.length(); i++) {
            if (i > 0 && (integer.length() - i) % 3 == 0) {
                grouped.append('.');
            }
            grouped.append(integer.charAt(i));
        }
        return (negative ? "-" : "") + grouped + "," + decimals;
    }

    /** Cantidad o tipo sin ceros sobrantes y con coma decimal: {@code 10}, {@code 2,5}. */
    static String number(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    /** Fecha con el patrón dado. */
    static String date(LocalDate date, String pattern) {
        return date.format(DateTimeFormatter.ofPattern(pattern));
    }

    /** Fecha con el mes en letra: {@code 2 de marzo de 2026}. */
    static String longDate(LocalDate date) {
        return date.getDayOfMonth() + " de " + MONTHS.get(date.getMonthValue() - 1) + " de " + date.getYear();
    }

    /** Importe redondeado a céntimos. */
    static BigDecimal cents(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
