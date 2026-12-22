package me.cortex.voxy.client.world;

final class TerrainMatcher {
    static final byte AIR = 0;
    static final byte FLUID = 1;
    static final byte BEDROCK = 2;
    static final byte SOLID = 3;

    enum Result {
        SAME,
        SIMILAR,
        DIFFERENT,
        UNSURE
    }

    private static final double SAME_SCORE = 0.3;
    private static final double SINGLE_CHUNK_SAME_SCORE = 0.5;
    private static final double DIFFERENT_SCORE = 0.15;
    private static final int RELIABLE_CHUNKS = 4;
    private static final int MIN_INFORMATION = 100;

    private static final class Score {
        private double matching, total;

        private double get() {
            return this.total < MIN_INFORMATION?Double.NaN:this.matching/this.total;
        }
    }

    private final Score terrain = new Score();
    private final Score bedrock = new Score();
    private long matchingChanges, totalChanges;
    private int chunks;

    void add(byte[] a, byte[] b, int height) {
        if (a.length != 256*height || b.length != 256*height) throw new IllegalArgumentException();
        this.chunks++;

        int[] countA = new int[height<<4];
        int[] countB = new int[height<<4];
        int[] countBoth = new int[height<<4];
        for (int column = 0; column < a.length; column += height) {
            for (int y = 1; y < height; y++) {
                int changeA = (a[column+y-1]<<2)|a[column+y];
                int changeB = (b[column+y-1]<<2)|b[column+y];
                if (isChange(changeA)) countA[(y<<4)|changeA]++;
                if (isChange(changeB)) countB[(y<<4)|changeB]++;
                if (isChange(changeA) && changeA == changeB) countBoth[(y<<4)|changeA]++;
            }
        }

        for (int i = 0; i < countA.length; i++) {
            int either = countA[i]+countB[i]-countBoth[i];
            if (either == 0) continue;
            double expected = countA[i]*(double)countB[i]/256;
            var score = ((i>>2)&3) == BEDROCK || (i&3) == BEDROCK?this.bedrock:this.terrain;
            score.matching += countBoth[i]-expected;
            score.total += either-expected;
            this.matchingChanges += countBoth[i];
            this.totalChanges += either;
        }
    }

    private static boolean isChange(int change) {
        return (change>>2) != (change&3);
    }

    int chunks() {
        return this.chunks;
    }

    boolean isReliable() {
        return RELIABLE_CHUNKS <= this.chunks;
    }

    Result result() {
        double bedrock = this.bedrock.get();
        boolean useBedrock = !Double.isNaN(bedrock);
        double score = useBedrock?bedrock:this.terrain.get();
        if (score >= (this.isReliable() && !useBedrock?SAME_SCORE:SINGLE_CHUNK_SAME_SCORE)) return Result.SAME;
        if (this.totalChanges != 0 && this.matchingChanges >= this.totalChanges*0.9) return Result.SIMILAR;
        return this.isReliable() && score <= DIFFERENT_SCORE?Result.DIFFERENT:Result.UNSURE;
    }
}
