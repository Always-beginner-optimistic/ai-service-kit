package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * Coarse cosine similarity over character bigrams.
 *
 * <p>Good enough to tell "新生儿黄疸" from "肠胀气", and — more importantly —
 * explanatory: every score can be shown next to the two strings it compared,
 * which a 1536-dimension embedding cannot. It is also dependency-free, so the
 * demo has no model download and no vector store.</p>
 *
 * <p>Not a production semantic matcher: synonyms with zero character overlap
 * ("肚胀" vs "腹部不适") only match through the alias list.</p>
 */
public final class CosineSimilarity {

    private CosineSimilarity() {
    }

    public static double score(String left, String right) {
        if (left == null || right == null) {
            return 0.0;
        }
        String a = normalize(left);
        String b = normalize(right);
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        if (a.equals(b)) {
            return 1.0;
        }

        int[] va = bigramVector(a);
        int[] vb = bigramVector(b);

        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;
        // Both vectors live in the same fixed space: every bigram hashes to a
        // slot, so a dot product over slots is the cosine of the counts.
        int n = Math.min(va.length, vb.length);
        for (int i = 0; i < n; i++) {
            dot += (double) va[i] * vb[i];
            normA += (double) va[i] * va[i];
            normB += (double) vb[i] * vb[i];
        }
        if (normA == 0.0 || normB == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private static String normalize(String raw) {
        return raw.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\\p{Punct}，。！？、；：]", "");
    }

    private static int[] bigramVector(String s) {
        // Sized to a small power of two so collisions stay rare for short
        // Chinese labels but memory stays trivial.
        int[] v = new int[512];
        if (s.length() == 1) {
            v[Math.floorMod(s.charAt(0), v.length)]++;
            return v;
        }
        for (int i = 0; i + 1 < s.length(); i++) {
            int h = s.substring(i, i + 2).hashCode();
            v[Math.floorMod(h, v.length)]++;
        }
        return v;
    }
}
