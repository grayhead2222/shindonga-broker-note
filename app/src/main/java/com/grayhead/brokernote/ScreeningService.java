package com.grayhead.brokernote;

import android.net.Uri;
import android.telecom.Call;
import android.telecom.CallScreeningService;

/** '발신자 표시 및 스팸 앱'으로 지정했을 때 들어오는 경로. 전화는 막지 않고 그대로 연결합니다. */
public class ScreeningService extends CallScreeningService {
    @Override
    public void onScreenCall(Call.Details details) {
        try {
            if (details.getCallDirection() == Call.Details.DIRECTION_INCOMING) {
                Uri h = details.getHandle();
                if (h != null) PopupManager.onIncoming(this, h.getSchemeSpecificPart());
            }
        } finally {
            respondToCall(details, new CallResponse.Builder().build());
        }
    }
}
