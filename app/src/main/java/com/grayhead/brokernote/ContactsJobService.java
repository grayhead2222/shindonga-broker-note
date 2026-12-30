package com.grayhead.brokernote;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 폰 연락처가 바뀌면 실행: 동호수가 들어간 새 연락처 가져오기 */
public class ContactsJobService extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        AutoContacts.runAsync(this, () -> {
            jobFinished(params, false);
            AutoContacts.scheduleWatch(getApplicationContext());   // 다음 변경도 감지하도록 다시 등록
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return true; }
}
