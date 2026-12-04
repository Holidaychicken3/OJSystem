public class Checker {
    public static void main(String[] args) throws Exception {
        String userOutput = java.nio.file.Files.readString(
                java.nio.file.Path.of(args[1])).trim();
        String expectedOutput = java.nio.file.Files.readString(
                java.nio.file.Path.of(args[2])).trim();
        System.exit(userOutput.equals(expectedOutput) ? 0 : 1);
    }
}
