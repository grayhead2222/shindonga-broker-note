package com.grayhead.brokernote;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** 6시간마다 팝업 데이터를 새로 받습니다 */
public class SyncJobService extends JobService {
    private static final int JOB_ID = 2026;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(JOB_ID) != null) return;
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, SyncJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(6L * 60 * 60 * 1000)
                .setPersisted(true)
                .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        LogQueue.flushAsync(this);
        SmsScanner.scanSentAsync(this);
        AutoContacts.runAsync(this, null);
        SummaryRetry.runAsync(this);
        Sync.runAsync(this, (ok, msg) -> jobFinished(params, !ok));
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return true; }
}
