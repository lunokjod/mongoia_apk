package com.mongoia.app;

import android.content.Context;

import com.google.android.gms.cast.CastMediaControlIntent;
import com.google.android.gms.cast.framework.CastOptions;
import com.google.android.gms.cast.framework.OptionsProvider;
import com.google.android.gms.cast.framework.SessionProvider;

import java.util.List;

/**
 * Entry point of the Google Cast SDK: the manifest meta-data
 * com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME points here.
 *
 * MongoIA sends media to the Chromecast's own Default Media Receiver, so any audio, video or
 * image URL can be cast without registering a receiver application.
 */
public class CastOptionsProvider implements OptionsProvider {

    @Override
    public CastOptions getCastOptions(Context context) {
        return new CastOptions.Builder()
                .setReceiverApplicationId(
                        CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
                /* the receiver is left running when MongoIA lets go of the device: what is
                   playing on the television carries on (cast_disconnect says so, cast_control
                   stop stops it) */
                .setStopReceiverApplicationWhenEndingSession(false)
                .build();
    }

    @Override
    public List<SessionProvider> getAdditionalSessionProviders(Context context) {
        return null;
    }
}
