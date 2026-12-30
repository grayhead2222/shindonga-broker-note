package com.grayhead.brokernote;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 문자함이 바뀌면 실행: 등록된 번호로 보낸 문자를 상담기록에 */
public class SmsJobService extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        SmsScanner.scanSentAsync(this);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            jobFinished(params, false);
            SmsScanner.scheduleWatch(getApplicationContext());   // 다음 변경도 감지
        }, 5000);
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return true; }
}
