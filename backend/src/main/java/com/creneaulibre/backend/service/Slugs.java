package com.creneaulibre.backend.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;

final class Slugs {

    /** Taille de la colonne clinics.slug. */
    private static final int MAX_LENGTH = 100;

    private Slugs() {
    }

    /** « Clinique Cœur-Santé » donne « clinique-coeur-sante ». */
    static String from(String name) {
        String ascii = Normalizer.normalize(name.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace("œ", "oe")
                .replace("æ", "ae");
        String slug = ascii.replaceAll("[^a-z0-9]+", "-");
        slug = slug.substring(0, Math.min(slug.length(), MAX_LENGTH)).replaceAll("^-|-$", "");
        // Nom sans aucun caractère latin : rien à dériver, donc suffixe aléatoire pour éviter les collisions.
        return slug.isEmpty() ? "clinique-" + UUID.randomUUID().toString().substring(0, 8) : slug;
    }
}
