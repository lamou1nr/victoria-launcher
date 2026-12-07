// SPDX-License-Identifier: Apache-2.0
//
// What the Google app's launcher overlay calls back on. See ILauncherOverlay.aidl for where
// this comes from; it is unchanged.
package com.google.android.libraries.launcherclient;

interface ILauncherOverlayCallback {

    oneway void overlayScrollChanged(float progress);

    oneway void overlayStatusChanged(int status);

}
