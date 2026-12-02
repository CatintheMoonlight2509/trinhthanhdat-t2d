package org.dslul.openboard.inputmethod.compat

import android.content.pm.PackageInfo

/**
 * A class to encapsulate work-arounds specific to particular apps.
 */
class AppWorkaroundsUtils(private val mPackageInfo: PackageInfo?) {
    override fun toString(): String {
        // SDK 35: PackageInfo.applicationInfo là nullable -> gán local val để smart-cast hoạt động.
        val appInfo = mPackageInfo?.applicationInfo ?: return ""
        val s = StringBuilder()
        s.append("Target application : ")
                .append(appInfo.name)
                .append("\nPackage : ")
                .append(appInfo.packageName)
                .append("\nTarget app sdk version : ")
                .append(appInfo.targetSdkVersion)
        return s.toString()
    }

}