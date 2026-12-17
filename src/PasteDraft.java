package dev.linuxpocket;

// All access is on the activity thread. At most one bounded text is retained,
// either queued to a specific desktop or offered for manual recovery.
final class PasteDraft {
    static final class Attempt {
        final Object desktop;
        final String text;
        Attempt(Object target,String value){desktop=target;text=value;}
    }
    private Attempt pending;
    private String interrupted="";

    void accepted(Attempt attempt){
        if(pending!=null||attempt.text.isEmpty()||!RfbKeyboard.fits(attempt.text))
            throw new IllegalStateException("Invalid paste transition");
        interrupted="";
        pending=attempt;
    }
    boolean finish(Attempt attempt,boolean socketWritten){
        if(attempt==null||pending!=attempt)return false;
        interrupted=socketWritten?"":pending.text;
        pending=null;
        return true;
    }
    Attempt pending(){return pending;}
    String text(){return pending==null?interrupted:pending.text;}
    boolean recoverable(){return !interrupted.isEmpty();}
}
