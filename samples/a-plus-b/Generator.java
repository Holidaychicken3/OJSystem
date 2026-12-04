public class Generator {
    public static void main(String[] args) throws Exception {
        // 随机种子和用例数量都由生成器代码决定，平台不传参数。
        long seed = 20241204L;
        int caseCount = 2;
        for (int caseNo = 1; caseNo <= caseCount; caseNo++) {
            java.util.Random random = new java.util.Random(seed + caseNo * 1000003L);
            long bound = caseNo == 1 ? 1000L : 1_000_000_000L;
            long a = Math.floorMod(random.nextLong(), bound);
            long b = Math.floorMod(random.nextLong(), bound);
            String input = a + " " + b + System.lineSeparator();
            java.nio.file.Files.writeString(java.nio.file.Path.of(caseNo + ".in"), input);
        }
    }
}
