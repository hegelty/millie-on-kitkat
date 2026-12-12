package me.hegelty.kitkatwrapper;

public final class EpubLayoutBatchTest {
    public static void main(String[] args) {
        for (String id : new String[] {"y", "x", "$"}) {
            String prefix = "(" + id + "=this.spine.items.slice()).sort(comparator),m=";
            String formula = "Math.min(Math.max(Math.floor(" + id + ".length/10),1),5)";
            String original = prefix + formula + ",next()";
            String result = EpubLayoutBatch.rewrite(original);
            if (!result.equals(original.replace(",5)", ",1)"))) throw new AssertionError(id);
            for (String other : new String[] {
                    formula, original + original, original.replace("spine", "other"),
                    original.replace("/10", "/11"), original.replace(id + ".length", "z.length"),
                    prefix + new String(new char[257]) + formula, result
            }) {
                if (EpubLayoutBatch.rewrite(other) != other) throw new AssertionError("unexpected change");
            }
        }
    }
}
