package com.widgetshub.app.root;

import android.os.Bundle;

interface IRootRingerService {
    boolean setRingerModeInternal(int mode);
    Bundle cleanJunkAndBoost();
    Bundle readHardwareVitals();
    boolean setSystemIntSetting(String key, int value);
}
