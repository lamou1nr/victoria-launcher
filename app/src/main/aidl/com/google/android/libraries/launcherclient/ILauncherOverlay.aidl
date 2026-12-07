// SPDX-License-Identifier: Apache-2.0
//
// The Google app's launcher overlay service, as the Google app itself declares it. The package
// and the order of the methods are the wire format and must not change.
//
// Taken from Lawnchair (https://github.com/LawnchairLauncher/lawnchair, branch 16-dev, commit
// 7377975f, lawnchair/aidl/com/google/android/libraries/launcherclient/), Apache License 2.0,
// a copy of which is in LICENSES/Apache-2.0.txt. The only change is the explicit import of
// Bundle.
package com.google.android.libraries.launcherclient;

import android.os.Bundle;
import android.view.WindowManager.LayoutParams;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;

interface ILauncherOverlay {

    oneway void startScroll();

    oneway void onScroll(in float progress);

    oneway void endScroll();

    oneway void windowAttached(in LayoutParams lp, in ILauncherOverlayCallback cb, in int flags);

    oneway void windowDetached(in boolean isChangingConfigurations);

    oneway void closeOverlay(in int flags);

    oneway void onPause();

    oneway void onResume();

    oneway void openOverlay(in int flags);

    oneway void requestVoiceDetection(in boolean start);

    String getVoiceSearchLanguage();

    boolean isVoiceDetectionRunning();

    boolean hasOverlayContent();

    oneway void windowAttached2(in Bundle bundle, in ILauncherOverlayCallback cb);

    oneway void unusedMethod();

    oneway void setActivityState(in int flags);

    boolean startSearch(in byte[] data, in Bundle bundle);

}
