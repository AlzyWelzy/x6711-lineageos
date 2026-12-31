package android.media.audiopolicy;
public class AudioMixingRule { public static final int RULE_MATCH_ATTRIBUTE_USAGE = 1; public static final int RULE_MATCH_UID = 4;
  public static class Builder { public Builder addMixRule(int r, Object p){return this;} public Builder addRule(android.media.AudioAttributes a, int r){return this;} public Builder voiceCommunicationCaptureAllowed(boolean b){return this;} public Builder allowPrivilegedPlaybackCapture(boolean b){return this;} public AudioMixingRule build(){return null;} } }
