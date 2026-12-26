package cn.manying.player;

import android.content.Context;
import androidx.annotation.OptIn;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import java.util.ArrayList;
import java.util.Comparator;

/** Only reorder decoders Android already advertises for the requested stream.
 * An emulator bridge is never preferred over a working local Android decoder. */
final class DecoderPolicy {
    private volatile boolean fallback;
    private volatile boolean otherChoice;

    @OptIn(markerClass=UnstableApi.class)
    ExoPlayer player(Context context) {
        DefaultRenderersFactory factory=new DefaultRenderersFactory(context)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector((type,secure,tunneling)->{
                    ArrayList<MediaCodecInfo> codecs=new ArrayList<>(
                            MediaCodecSelector.DEFAULT.getDecoderInfos(type,secure,tunneling));
                    if(!secure&&!tunneling&&type.startsWith("video/")&&codecs.size()>1){
                        otherChoice=true;
                        final boolean preferLocal=fallback;
                        codecs.sort(Comparator.comparingInt(info->{
                            if(info.name.startsWith("c2.goldfish."))return 2;
                            if(preferLocal && !info.softwareOnly)return 1;
                            return 0;
                        }));
                    }
                    return codecs;
                });
        return new ExoPlayer.Builder(context,factory).build();
    }
    boolean canRetry(int code){
        if(!otherChoice||fallback)return false;
        if(code!=PlaybackException.ERROR_CODE_DECODING_FAILED
                &&code!=PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                &&code!=PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED)return false;
        fallback=true;
        return true;
    }
}
