package io.github.alwaysbeginner.aiservicekit.tag;

/**
 * 基于汉字二元组的粗粒度余弦相似度。
 *
 * <p>分清「新生儿黄疸」和「肠胀气」够用了，更重要的是它**可解释**：每个分数都能
 * 把它比对的那两个字符串摆在旁边给人看，1536 维的 embedding 做不到这一点。它还
 * 零依赖，所以这个 demo 不用下模型、不用向量库。</p>
 *
 * <p>它不是生产级的语义匹配器：字面上毫无重叠的同义词（「肚胀」和「腹部不适」）
 * 只能靠别名表命中。</p>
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
        // 两个向量落在同一个固定空间里：每个二元组都哈希到某个槽位，
        // 所以对槽位求点积，就是对计数向量求余弦。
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
        // 取 2 的幂：中文短标签下哈希碰撞足够罕见，内存开销又可以忽略。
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
