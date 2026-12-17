package nora.qa;

final class NoraOpenVpnOfflineProbe {
    private static native int evaluateSyntheticProfiles();

    public static void main(String[] args) {
        if (args.length != 1) throw new IllegalArgumentException("Expected test library path");
        System.load(args[0]);
        int result = evaluateSyntheticProfiles();
        if (result != 0) throw new AssertionError("Synthetic profile result: " + result);
        System.out.println("Host JVM successfully invoked OpenVPN offline JNI preflight");
    }
}
