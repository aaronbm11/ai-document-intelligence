package com.docintel.validation.internal;

import java.util.regex.Pattern;

/**
 * Comprueba el carácter de control de un DNI (8 cifras y letra), un NIE ({@code X}/{@code Y}/{@code Z}, 7 cifras y
 * letra) o un CIF (letra de organización, 7 cifras y carácter de control). Los identificadores extranjeros no se
 * reconocen.
 */
public final class TaxIdChecker {

    private static final String DNI_LETTERS = "TRWAGMYFPDXBNJZSQVHLCKE";
    private static final String CIF_CONTROL_LETTERS = "JABCDEFGHI";
    private static final String CIF_DIGIT_ONLY = "ABEH";
    private static final String CIF_LETTER_ONLY = "NPQRSW";
    private static final Pattern DNI = Pattern.compile("\\d{8}[A-Z]");
    private static final Pattern NIE = Pattern.compile("[XYZ]\\d{7}[A-Z]");
    private static final Pattern CIF = Pattern.compile("[ABCDEFGHJNPQRSUVW]\\d{7}[0-9A-J]");

    private TaxIdChecker() {}

    public static boolean isValid(String taxId) {
        if (taxId == null) {
            return false;
        }
        if (DNI.matcher(taxId).matches()) {
            return dniLetterMatches(taxId.substring(0, 8), taxId.charAt(8));
        }
        if (NIE.matcher(taxId).matches()) {
            String digits = "XYZ".indexOf(taxId.charAt(0)) + taxId.substring(1, 8);
            return dniLetterMatches(digits, taxId.charAt(8));
        }
        if (CIF.matcher(taxId).matches()) {
            return cifControlMatches(taxId);
        }
        return false;
    }

    private static boolean dniLetterMatches(String digits, char letter) {
        return DNI_LETTERS.charAt(Integer.parseInt(digits) % 23) == letter;
    }

    private static boolean cifControlMatches(String cif) {
        char organization = cif.charAt(0);
        String digits = cif.substring(1, 8);
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(i) - '0';
            if (i % 2 == 0) { // posiciones impares (1, 3, 5, 7)
                int doubled = digit * 2;
                sum += doubled / 10 + doubled % 10;
            } else { // posiciones pares (2, 4, 6)
                sum += digit;
            }
        }
        int control = (10 - sum % 10) % 10;
        char actual = cif.charAt(8);
        boolean digitMatches = actual == (char) ('0' + control);
        boolean letterMatches = actual == CIF_CONTROL_LETTERS.charAt(control);
        if (CIF_DIGIT_ONLY.indexOf(organization) >= 0) {
            return digitMatches;
        }
        if (CIF_LETTER_ONLY.indexOf(organization) >= 0) {
            return letterMatches;
        }
        return digitMatches || letterMatches;
    }
}
