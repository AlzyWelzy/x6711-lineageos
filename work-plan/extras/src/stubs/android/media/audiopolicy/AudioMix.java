package android.media.audiopolicy;
public class AudioMix { public static final int ROUTE_FLAG_LOOP_BACK_RENDER = 3;
  public static class Builder { public Builder(AudioMixingRule r){} public Builder setFormat(android.media.AudioFormat f){return this;} public Builder setRouteFlags(int f){return this;} public AudioMix build(){return null;} } }
