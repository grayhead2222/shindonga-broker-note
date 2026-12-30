package com.grayhead.brokernote;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/** 등록된 번호에서 문자가 오면 '상담기록에 저장할까요?' 카드 */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        SmsMessage[] msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (msgs == null || msgs.length == 0) return;
        String from = msgs[0].getOriginatingAddress();
        StringBuilder body = new StringBuilder();
        for (SmsMessage m : msgs) if (m != null && m.getMessageBody() != null) body.append(m.getMessageBody());
        long ts = msgs[0].getTimestampMillis();
        SmsScanner.ask(context, from, body.toString(), ts > 0 ? ts : System.currentTimeMillis(), false);
        SmsScanner.scanSentAsync(context);
    }
}
