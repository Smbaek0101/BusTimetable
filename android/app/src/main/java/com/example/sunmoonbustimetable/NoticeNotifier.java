package com.example.sunmoonbustimetable;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.text.ParseException;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 관리자 공지 실시간 알림 (명세서 9장 NOTICE_PUSH).
 * 앱이 켜져 있는 동안(서버와 연결된 동안) 공지가 오면 폰 알림을 띄우고, 알림을 누르면 공지 내용을 연다.
 * 화면(공지 목록)은 {@link #addListener} 로 받아서 목록을 새로 고친다.
 */
final class NoticeNotifier {
    static final String PERMISSION = Manifest.permission.POST_NOTIFICATIONS;
    private static final String CHANNEL_ID = "notice";

    /** 공지 목록 화면 등에서 새 공지를 받거나(NOTICE_PUSH) 공지가 지워졌을 때(NOTICE_DELETED) */
    interface Listener {
        void onNotice(JSONObject notice);
    }

    private static boolean installed;
    private static final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();

    private NoticeNotifier() {
    }

    /** 앱 시작 때 한 번 (MainActivity). 앱이 살아 있는 동안 계속 받는다 */
    static synchronized void install(Context context) {
        if (installed) return;
        installed = true;
        Context app = context.getApplicationContext();
        createChannel(app);
        ShuttleClient.getInstance().addEventListener((event, data) -> {
            // 시간표 변경: 화면이 꺼져 있어도 다음 조회 때 노선 목록부터 새로 받도록
            if ("SCHEDULE_UPDATED".equals(event)) BusRepository.clearRouteCache();
            if ("NOTICE_PUSH".equals(event)) {
                show(app, data);
                for (Listener l : listeners) l.onNotice(data);
            } else if ("NOTICE_UPDATED".equals(event)) {
                // 관리자가 공지 상단 고정을 바꿈: 폰 알림 없이 공지 목록만 다시 받기
                for (Listener l : listeners) l.onNotice(data);
            } else if ("NOTICE_DELETED".equals(event)) {
                // 관리자가 공지를 지움: 남아 있는 폰 알림을 지우고 공지 목록 다시 받기
                NotificationManagerCompat.from(app).cancel(CHANNEL_ID, data.optInt("noticeId", 0));
                for (Listener l : listeners) l.onNotice(data);
            }
        });
    }

    static void addListener(Listener listener) {
        listeners.add(listener);
    }

    static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** Android 13 이상은 알림 권한을 따로 받아야 함 */
    static boolean isPermissionNeeded(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED;
    }

    private static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.notice_channel_name), NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.notice_channel_description));
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private static void show(Context context, JSONObject notice) {
        if (isPermissionNeeded(context)) return;   // 권한 거부: 알림 없이 목록만 갱신
        int noticeId = notice.optInt("noticeId", 0);
        String title = notice.optString("title");
        String content = notice.optString("content");

        // 알림을 누르면 공지 상세 화면 (목록에서 누를 때와 같은 내용)
        Intent open = new Intent(context, PostDetailActivity.class)
                .putExtra("title", title)
                .putExtra("author", context.getString(R.string.notice_author_admin))
                .putExtra("body", content)
                .putExtra("createdAt", parseTime(notice.optString("createdAt")))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent tap = PendingIntent.getActivity(context, noticeId, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.bus_home_icon_notice)
                .setContentTitle(context.getString(R.string.notice_push_title, title))
                .setContentText(content)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(content))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(tap);
        try {
            NotificationManagerCompat.from(context).notify(CHANNEL_ID, noticeId, builder.build());
        } catch (SecurityException e) {
            Log.w("NoticeNotifier", "알림 권한 없음", e);
        }
    }

    private static long parseTime(String text) {
        try {
            return BusRepository.dateFormat("yyyy-MM-dd HH:mm").parse(text).getTime();
        } catch (ParseException | NullPointerException e) {
            return System.currentTimeMillis();
        }
    }
}
