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
                if (h != null) {
                    // 잠금·화면 꺼짐이면: 삼성 전체 화면 전화가 먼저 뜨게 두고 카드는 휴대폰이 띄워 줌(전체 화면 알림)
                    // 사용 중이면: 앱이 깨어난 지금 바로 카드 (조금만 지나도 삼성이 다시 막음)
                    android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
                    android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
                    boolean idle = (km != null && km.isKeyguardLocked()) || (pm != null && !pm.isInteractive());
                    if (Store.fullCallScreen(this) && idle) PopupManager.onIncomingDeferred(this, h.getSchemeSpecificPart());
                    else PopupManager.onIncoming(this, h.getSchemeSpecificPart());
                }
                Store.put(this, "diag_screening", "발신자 표시 앱 경로로 감지됨");
            }
        } finally {
            respondToCall(details, new CallResponse.Builder().build());
        }
    }
}
