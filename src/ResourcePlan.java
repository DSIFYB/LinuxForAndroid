package dev.linuxpocket;

// Low byte: vCPUs; next 16 bits: guest MiB; high byte: work-profile fallback.
final class ResourcePlan {
    static { System.loadLibrary("policy"); }
    private ResourcePlan() {}
    static native int decide(int availableMiB,int androidThresholdMiB,int thermal,
            boolean saver,boolean arm,boolean requestedWork,int availableProcessors);
    static int profile(int decision){ return decision & 0x00ffffff; }
    static String fallback(int decision){
        switch(decision >>> 24){
            case 1:return "нагрев";
            case 2:return "энергосбережение";
            case 3:return "мало доступных ядер";
            case 4:return "резерв памяти Android";
            default:return "";
        }
    }
}
