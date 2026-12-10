package com.docintel.evaluation.dataset;

import java.util.Random;

/**
 * NIF/CIF inventados a partir de números aleatorios con la semilla. Los CIF de sociedades ({@code A} o {@code B}) llevan
 * un dígito de control calculado; {@link #withWrongControl(String)} lo cambia para el error sembrado.
 */
final class TaxIds {

    private TaxIds() {}

    /** CIF con letra de organización {@code A} o {@code B}, 7 cifras y dígito de control correcto. */
    static String cif(Random random) {
        char organization = random.nextBoolean() ? 'A' : 'B';
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            digits.append(random.nextInt(10));
        }
        return organization + digits.toString() + control(digits.toString());
    }

    /** Dígito de control de un CIF (A y B usan dígito). */
    static int control(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(i) - '0';
            if (i % 2 == 0) {
                int doubled = digit * 2;
                sum += doubled / 10 + doubled % 10;
            } else {
                sum += digit;
            }
        }
        return (10 - sum % 10) % 10;
    }

    /** El mismo CIF con el dígito de control cambiado (siempre incorrecto). */
    static String withWrongControl(String cif) {
        int right = cif.charAt(8) - '0';
        return cif.substring(0, 8) + (right + 5) % 10;
    }
}
