package com.musicplayer.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements SoundDialog.Host {

    private static final String GLOBAL = "__global__";

    private PlayerService svc;
    private boolean bound = false;
    private boolean dragging = false;
    private VisualizerView viz;
    private TextView title, sub, hist, timeTv;
    private android.widget.ImageView playBtn, heartBtn, shufBtn, repBtn;
    private android.app.Dialog pageDlg;
    private final List<String> localDur = new ArrayList<>();
    private android.widget.ImageView art;
    private LinearLayout info;
    private boolean full = false;
    private SeekBar seek;
    private RadioStore radio;
    private final Limiter limiter = new Limiter();
    private TrackSettings cur = new TrackSettings();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<MediaItem> localItems = new ArrayList<>();
    private final List<String> localNames = new ArrayList<>();

    // ---------- запуск ----------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        radio = new RadioStore(this);
        buildUi();
        askPermissions();

        Intent i = new Intent(this, PlayerService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        bindService(i, conn, BIND_AUTO_CREATE);
    }

    private String readPerm() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean hasPerm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void askPermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> need = new ArrayList<>();
        if (!hasPerm(readPerm())) need.add(readPerm());
        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && !hasPerm(Manifest.permission.POST_NOTIFICATIONS)) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        attachFx();
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, IBinder b) {
            svc = ((PlayerService.LocalBinder) b).getService();
            bound = true;
            svc.player.addListener(listener);
            applyForCurrent();
            attachFx();
            refreshUi();
            ui.post(tick);
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            bound = false;
            svc = null;
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        if (bound) attachFx();
    }

    @Override
    protected void onStop() {
        viz.release();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(tick);
        if (bound) {
            svc.player.removeListener(listener);
            unbindService(conn);
        }
        limiter.release();
        viz.release();
        super.onDestroy();
    }

    private void attachFx() {
        if (svc == null) return;
        int s = svc.audioSession();
        if (Build.VERSION.SDK_INT < 23 || hasPerm(Manifest.permission.RECORD_AUDIO)) viz.attach(s);
        limiter.attach(s);
        limiter.setEnabled(cur.limiter && boosted());
    }

    // ---------- слушатель плеера ----------

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onMediaItemTransition(MediaItem item, int reason) {
            if (isRadio(item)) {
                svc.stationName = item.mediaMetadata.artist == null ? "" : item.mediaMetadata.artist.toString();
                svc.nowTitle = "";
                svc.history.clear();
            } else {
                svc.stationName = "";
            }
            if (item != null && !isRadio(item)) {
                String old = getSharedPreferences("fav", MODE_PRIVATE).getString("recent", "");
                String out = item.mediaId;
                int n = 0;
                for (String id : old.split("\n")) {
                    if (!id.isEmpty() && !id.equals(item.mediaId) && n++ < 29) out += "\n" + id;
                }
                getSharedPreferences("fav", MODE_PRIVATE).edit().putString("recent", out).apply();
            }
            applyForCurrent();
            refreshUi();
        }

        @Override
        public void onMediaMetadataChanged(MediaMetadata m) { refreshUi(); }

        @Override
        public void onIsPlayingChanged(boolean playing) {
            playBtn.setImageDrawable(new Icon(playing ? "pause" : "play", Color.WHITE));
        }

        @Override
        public void onAudioSessionIdChanged(int id) { attachFx(); }
    };

    private boolean isRadio(MediaItem it) {
        return it != null && it.mediaId.toLowerCase().startsWith("http");
    }

    // ---------- настройки трека ----------

    private String trackKey() {
        if (svc == null) return GLOBAL;
        MediaItem it = svc.player.getCurrentMediaItem();
        return it == null ? GLOBAL : it.mediaId;
    }

    private void applyForCurrent() {
        if (svc == null) return;
        String k = trackKey();
        cur = TrackSettings.has(this, k) ? TrackSettings.load(this, k) : TrackSettings.load(this, GLOBAL);
        pushSettings();
    }

    private void pushSettings() {
        if (svc == null) return;
        int nb = svc.eq == null ? 0 : svc.eq.getNumberOfBands();
        for (int i = 0; i < nb; i++) svc.setBand(i, i < cur.bands.length ? cur.bands[i] : 0);
        svc.setBass(cur.bass);
        svc.setVirtualizer(cur.virt);
        svc.setLoudness(cur.loudMb);
        svc.player.setPlaybackParameters(new PlaybackParameters(cur.speed, cur.pitch));
        svc.player.setVolume((float) Math.pow(10.0, cur.preampMb / 2000.0));
        limiter.setEnabled(cur.limiter && boosted());
    }

    // лимитер нужен, только когда что-то усиливает сигнал
    private boolean boosted() {
        boolean up = cur.bass > 0 || cur.virt > 0 || cur.loudMb > 0;
        for (int b : cur.bands) up |= b > 0;
        return up;
    }

    private void persist() {
        cur.save(this, perTrack() ? trackKey() : GLOBAL);
    }

    @Override public TrackSettings cur() { return cur; }

    @Override
    public void onChanged() {
        pushSettings();
        persist();
    }

    @Override
    public boolean perTrack() {
        String k = trackKey();
        return !k.equals(GLOBAL) && TrackSettings.has(this, k);
    }

    @Override
    public void setPerTrack(boolean on) {
        String k = trackKey();
        if (k.equals(GLOBAL)) return;
        if (on) {
            cur.save(this, k);
        } else {
            TrackSettings.delete(this, k);
            cur = TrackSettings.load(this, GLOBAL);
            pushSettings();
        }
    }

    @Override
    public void resetAll() {
        cur = new TrackSettings();
        pushSettings();
        persist();
    }

    // ---------- экран ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    private android.graphics.drawable.GradientDrawable glass(int radius, int strokeDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor((uiColor() & 0x00FFFFFF) | 0x2A000000);
        g.setStroke(dp(strokeDp), (uiColor() & 0x00FFFFFF) | (strokeDp > 1 ? 0xFF000000 : 0x66000000));
        g.setCornerRadius(dp(radius));
        return g;
    }

    private android.widget.ImageView icon(String kind, int size, int pad, View.OnClickListener l) {
        android.widget.ImageView v = new android.widget.ImageView(this);
        v.setImageDrawable(new Icon(kind, Color.WHITE));
        v.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        v.setOnClickListener(l);
        return v;
    }

    private LinearLayout row(View... items) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : items) r.addView(v);
        return r;
    }

    // растягивает кнопки поровну
    private LinearLayout spread(View... items) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : items) {
            android.widget.FrameLayout f = new android.widget.FrameLayout(this);
            android.view.ViewGroup.LayoutParams old = v.getLayoutParams();
            f.addView(v, new android.widget.FrameLayout.LayoutParams(old.width, old.height, Gravity.CENTER));
            r.addView(f, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        return r;
    }

    private View tab(String kind, String label, View.OnClickListener l) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        android.widget.ImageView i = icon(kind, 36, 7, l);
        i.setBackground(glass(18, 1));
        t.addView(i);
        TextView tv = text(11, Color.WHITE);
        tv.setText(label);
        t.addView(tv);
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(80), -2));
        return t;
    }

    private int uiColor() {
        return getSharedPreferences("look", MODE_PRIVATE).getInt("ui", 0xFFB026FF);
    }

    private int shade(float k) {
        int c = uiColor();
        return Color.rgb((int) (Color.red(c) * k), (int) (Color.green(c) * k), (int) (Color.blue(c) * k));
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{shade(0.4f), shade(0.12f), shade(0.04f)}));

        // обложка, поверх неё прозрачная визуализация и верхние значки
        android.widget.FrameLayout cover = new android.widget.FrameLayout(this);
        art = new android.widget.ImageView(this);
        art.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        art.setOnTouchListener(new View.OnTouchListener() {
            private float x0;
            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) x0 = e.getX();
                else if (e.getAction() == android.view.MotionEvent.ACTION_UP && svc != null) {
                    float dx = e.getX() - x0;
                    if (dx < -dp(60)) svc.player.seekToNextMediaItem();
                    else if (dx > dp(60)) svc.player.seekToPreviousMediaItem();
                }
                return true;
            }
        });
        VisualizerView back = new VisualizerView(this);
        back.backdrop = true;
        back.loadLook();
        cover.addView(art, new android.widget.FrameLayout.LayoutParams(-1, -1));
        cover.addView(back, new android.widget.FrameLayout.LayoutParams(-1, -1));
        cover.addView(icon("menu", 48, 12, v -> showDrawer()),
                new android.widget.FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START));
        cover.addView(icon("more", 48, 12, v -> showMore()),
                new android.widget.FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END));
        root.addView(cover, new LinearLayout.LayoutParams(-1, 0, 1f));

        viz = new VisualizerView(this);
        viz.setOnClickListener(v -> toggleFull());

        info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(16), dp(6), dp(16), dp(8));

        title = text(21, Color.WHITE);
        sub = text(14, 0xFFB9B3D0);
        hist = text(12, 0xFF8A84A8);
        title.setGravity(Gravity.START);
        sub.setGravity(Gravity.START);
        title.setSingleLine(true);
        hist.setMaxLines(3);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(title);
        names.addView(sub);
        names.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        heartBtn = icon("heart", 44, 9, v -> toggleFavorite());
        info.addView(row(names, heartBtn));
        info.addView(hist);

        seek = new SeekBar(this);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(uiColor()));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(uiColor()));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { }
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (svc != null) svc.player.seekTo(s.getProgress() * 1000L);
            }
        });
        timeTv = text(12, 0xFFB9B3D0);
        info.addView(seek);
        info.addView(timeTv);

        playBtn = icon("play", 72, 18, v -> {
            if (svc == null) return;
            if (svc.player.isPlaying()) svc.player.pause(); else svc.player.play();
        });
        playBtn.setBackground(glass(36, 2));
        shufBtn = icon("shuffle", 44, 10, v -> {
            if (svc != null) svc.player.setShuffleModeEnabled(!svc.player.getShuffleModeEnabled());
        });
        repBtn = icon("repeat", 44, 10, v -> {
            if (svc != null) svc.player.setRepeatMode(svc.player.getRepeatMode() == Player.REPEAT_MODE_ONE
                    ? Player.REPEAT_MODE_ALL : Player.REPEAT_MODE_ONE);
        });
        info.addView(spread(shufBtn,
                icon("prev", 52, 10, v -> { if (svc != null) svc.player.seekToPrevious(); }),
                playBtn,
                icon("next", 52, 10, v -> { if (svc != null) svc.player.seekToNext(); }),
                repBtn));
        info.addView(viz, new LinearLayout.LayoutParams(-1, dp(110)));
        viz.twin = back;
        info.addView(spread(
                tab("radio", "Радио", v -> showRadio()),
                tab("bars", "Визуализация", v -> showVisuals(false)),
                tab("list", "Плейлист", v -> showLocal()),
                tab("more", "Ещё", v -> showMore())));

        root.addView(info);
        setContentView(root);
    }

    private java.util.Set<String> favorites() {
        return new java.util.HashSet<>(getSharedPreferences("fav", MODE_PRIVATE)
                .getStringSet("ids", new java.util.HashSet<String>()));
    }

    private void toggleFavorite() {
        if (svc == null || svc.player.getCurrentMediaItem() == null) return;
        String id = svc.player.getCurrentMediaItem().mediaId;
        java.util.Set<String> f = favorites();
        if (!f.remove(id)) f.add(id);
        getSharedPreferences("fav", MODE_PRIVATE).edit().putStringSet("ids", f).apply();
        refreshUi();
    }

    private void showMore() {
        new AlertDialog.Builder(this).setItems(new String[]{"Настройки звука", "Внешний вид"}, (d, i) -> {
            if (i == 1) AppearanceDialog.show(this, viz);
            else if (svc != null) SoundDialog.show(this, svc, this);
        }).show();
    }

    // отдельный экран со стрелкой назад
    private LinearLayout page(String name) {
        if (pageDlg != null) pageDlg.dismiss();
        pageDlg = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setFitsSystemWindows(true);
        box.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{shade(0.3f), shade(0.05f)}));
        TextView h = text(22, Color.WHITE);
        h.setText("\u2190   " + name);
        h.setGravity(Gravity.START);
        h.setPadding(0, 0, 0, dp(12));
        h.setOnClickListener(v -> pageDlg.dismiss());
        box.addView(h);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        pageDlg.setContentView(box);
        pageDlg.show();
        return list;
    }

    private View card(String kind, String name, String note, View.OnClickListener l) {
        android.widget.ImageView pic = icon(kind, 46, 10, l);
        pic.setBackground(glass(12, 1));
        TextView t = text(16, Color.WHITE);
        t.setGravity(Gravity.START);
        t.setSingleLine(true);
        t.setText(name);
        TextView n = text(12, 0xFFB9B3D0);
        n.setGravity(Gravity.START);
        n.setText(note);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, 0, 0);
        col.addView(t);
        col.addView(n);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout r = row(pic, col);
        r.setPadding(dp(8), dp(8), dp(8), dp(8));
        r.setBackground(glass(16, 1));
        r.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        r.setLayoutParams(lp);
        return r;
    }

    // касание визуализации: на весь экран и обратно
    private void toggleFull() {
        full = !full;
        ((View) art.getParent()).setVisibility(full ? View.GONE : View.VISIBLE);
        for (int i = 0; i < info.getChildCount(); i++) {
            View v = info.getChildAt(i);
            if (v != viz) v.setVisibility(full ? View.GONE : View.VISIBLE);
        }
        viz.getLayoutParams().height = full ? getResources().getDisplayMetrics().heightPixels - dp(80) : dp(110);
        viz.requestLayout();
        viz.radio = !full && svc != null && isRadio(svc.player.getCurrentMediaItem());
    }

    private void refreshUi() {
        if (svc == null) return;
        MediaItem item = svc.player.getCurrentMediaItem();
        boolean rd = isRadio(item);
        heartBtn.setImageDrawable(new Icon(item != null && favorites().contains(item.mediaId) ? "heartFull" : "heart", uiColor()));
        shufBtn.setAlpha(svc.player.getShuffleModeEnabled() ? 1f : 0.45f);
        repBtn.setAlpha(svc.player.getRepeatMode() == Player.REPEAT_MODE_ONE ? 1f : 0.45f);
        MediaMetadata m = svc.player.getMediaMetadata();
        String t = m.title == null ? "" : m.title.toString();
        if (t.isEmpty()) t = rd ? "Подключаюсь\u2026" : "Выбери музыку или радио";
        title.setText(t);
        viz.radio = rd && !full;
        if (m.artworkData != null) {
            art.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(m.artworkData, 0, m.artworkData.length));
        } else {
            android.content.SharedPreferences look = getSharedPreferences("look", MODE_PRIVATE);
            art.setImageDrawable(look.getBoolean("logo", true)
                    ? new Logo(look.getInt("logoAlpha", 90) * 255 / 100) : null);
        }

        if (rd) {
            sub.setText(svc.stationName);
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < svc.history.size() && i <= 4; i++) {
                if (i == 1) sb.append("Играло раньше:");
                sb.append("\n").append(svc.history.get(i));
            }
            hist.setText(sb.toString());
        } else {
            sub.setText(m.artist == null ? "" : m.artist.toString());
            int next = svc.player.getNextMediaItemIndex();
            if (item != null && next != C.INDEX_UNSET && svc.player.getMediaItemCount() > 1) {
                MediaMetadata nm = svc.player.getMediaItemAt(next).mediaMetadata;
                hist.setText("Дальше: " + (nm.title == null ? "" : nm.title.toString()));
            } else {
                hist.setText("");
            }
        }
    }

    private String fmt(long ms) {
        long s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (svc != null) {
                boolean rd = isRadio(svc.player.getCurrentMediaItem());
                long d = svc.player.getDuration();
                long p = svc.player.getCurrentPosition();
                if (!rd && d > 0) {
                    seek.setEnabled(true);
                    if (!dragging) {
                        seek.setMax((int) (d / 1000));
                        seek.setProgress((int) (p / 1000));
                    }
                    timeTv.setText(fmt(p) + " / " + fmt(d));
                } else {
                    seek.setEnabled(false);
                    seek.setProgress(0);
                    timeTv.setText(rd ? "В эфире" : "");
                }
                refreshUi();
            }
            ui.postDelayed(this, 1000);
        }
    };

    // ---------- воспроизведение ----------

    private void playItems(List<MediaItem> items, int index) {
        if (svc == null) return;
        svc.history.clear();
        svc.nowTitle = "";
        svc.player.setMediaItems(items, index, 0);
        svc.player.setRepeatMode(Player.REPEAT_MODE_ALL);
        svc.player.prepare();
        svc.player.play();
    }

    private void loadLocal() {
        localItems.clear();
        localNames.clear();
        localDur.clear();
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION};
        Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                MediaStore.Audio.Media.IS_MUSIC + "!=0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE");
        if (c == null) return;
        try {
            while (c.moveToNext()) {
                Uri u = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
                String t = c.getString(1);
                String a = c.getString(2);
                boolean noArtist = a == null || a.equals("<unknown>");
                MediaMetadata.Builder mb = new MediaMetadata.Builder().setTitle(t);
                if (!noArtist) mb.setArtist(a);
                localItems.add(new MediaItem.Builder().setUri(u).setMediaId(u.toString())
                        .setMediaMetadata(mb.build()).build());
                localNames.add(noArtist ? t : a + " - " + t);
                localDur.add(fmt(c.getLong(3)));
            }
        } finally {
            c.close();
        }
    }

    private void showLocal() {
        if (svc == null) return;
        if (Build.VERSION.SDK_INT >= 23 && !hasPerm(readPerm())) {
            Toast.makeText(this, "Разреши доступ к музыке", Toast.LENGTH_LONG).show();
            askPermissions();
            return;
        }
        loadLocal();
        fillTracks(0);
    }

    // 0 все треки, 1 избранное, 2 недавние
    private void fillTracks(int mode) {
        LinearLayout list = page("Плейлист");
        String[] names = {"Все треки", "Избранное", "Недавние"};
        View[] tabs = new View[3];
        for (int t = 0; t < 3; t++) {
            final int m = t;
            tabs[t] = chip(names[t], t == mode, v -> fillTracks(m));
        }
        list.addView(row(tabs));
        final List<Integer> order = new ArrayList<>();
        if (mode == 2) {
            for (String id : getSharedPreferences("fav", MODE_PRIVATE).getString("recent", "").split("\n")) {
                for (int i = 0; i < localItems.size(); i++) {
                    if (localItems.get(i).mediaId.equals(id)) order.add(i);
                }
            }
        } else {
            java.util.Set<String> f = favorites();
            for (int i = 0; i < localItems.size(); i++) {
                if (mode == 0 || f.contains(localItems.get(i).mediaId)) order.add(i);
            }
        }
        final List<MediaItem> items = new ArrayList<>();
        for (int i : order) items.add(localItems.get(i));
        if (items.isEmpty()) list.addView(card("list", "Здесь пока пусто", "", null));
        else list.addView(card("shuffle", "Перемешать", items.size() + " треков", v -> {
            playItems(items, new java.util.Random().nextInt(items.size()));
            svc.player.setShuffleModeEnabled(true);
            pageDlg.dismiss();
        }));
        for (int k = 0; k < order.size(); k++) {
            final int at = k;
            list.addView(card("play", localNames.get(order.get(k)), localDur.get(order.get(k)), v -> {
                playItems(items, at);
                pageDlg.dismiss();
            }));
        }
    }

    private View chip(String label, boolean on, View.OnClickListener l) {
        TextView t = text(14, Color.WHITE);
        t.setText(label);
        t.setPadding(0, dp(10), 0, dp(10));
        t.setBackground(glass(16, on ? 2 : 1));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(3), 0, dp(3), dp(10));
        t.setLayoutParams(lp);
        return t;
    }

    // ---------- боковое меню и экраны ----------

    private void showDrawer() {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        android.widget.FrameLayout shadow = new android.widget.FrameLayout(this);
        shadow.setBackgroundColor(0x99000000);
        shadow.setOnClickListener(v -> dlg.dismiss());
        LinearLayout m = new LinearLayout(this);
        m.setOrientation(LinearLayout.VERTICAL);
        m.setClickable(true);
        m.setFitsSystemWindows(true);
        m.setPadding(dp(14), dp(40), dp(14), dp(14));
        m.setBackgroundColor(shade(0.14f));
        TextView h = text(24, Color.WHITE);
        h.setText("ATMOS\nСлушай. Наслаждайся.");
        h.setPadding(0, 0, 0, dp(20));
        m.addView(h);
        String[][] items = {{"play", "Плеер"}, {"radio", "Радио"}, {"list", "Плейлист"}, {"bars", "Визуализации"},
                {"gear", "Настройки звука"}, {"gear", "Настройки приложения"}, {"more", "О приложении"}};
        for (int i = 0; i < items.length; i++) {
            final int n = i;
            m.addView(card(items[i][0], items[i][1], "", v -> {
                dlg.dismiss();
                if (n == 1) showRadio();
                else if (n == 2) showLocal();
                else if (n == 3) showVisuals(false);
                else if (n == 4 && svc != null) SoundDialog.show(this, svc, this);
                else if (n == 5) showSettings();
                else if (n == 6) showAbout();
            }));
        }
        shadow.addView(m, new android.widget.FrameLayout.LayoutParams(
                getResources().getDisplayMetrics().widthPixels * 4 / 5, -1));
        dlg.setContentView(shadow);
        dlg.show();
    }

    private void showVisuals(final boolean onCover) {
        LinearLayout list = page("Визуализации");
        list.addView(row(chip("Под кнопками", !onCover, v -> showVisuals(false)),
                chip("На обложке", onCover, v -> showVisuals(true))));
        final VisualizerView preview = new VisualizerView(this);
        preview.backdrop = onCover;
        preview.loadLook();
        preview.setAlpha(1f);
        list.addView(preview, new LinearLayout.LayoutParams(-1, dp(170)));
        final android.content.SharedPreferences sp = getSharedPreferences(preview.prefs(), MODE_PRIVATE);
        final Runnable apply = () -> {
            viz.loadLook();
            preview.loadLook();
            preview.setAlpha(1f);
        };
        String[] names = {"Спектр баров", "Плавные волны", "Круговой спектр", "3D-спектр", "Частицы",
                "Неоновый пульс", "Жидкий свет", "Классический", "Вихрь", "Алмазный",
                "Сетка частиц", "HUD", "Hi-End", "Стрелки"};
        for (int i = 0; i < names.length; i += 2) {
            View[] pair = new View[2];
            for (int k = 0; k < 2; k++) {
                final int n = i + k;
                pair[k] = chip(names[n], false, v -> {
                    sp.edit().putInt("mode", n == 13 ? 1 : 0).putInt("vstyle", n == 13 ? 0 : n).apply();
                    apply.run();
                });
            }
            list.addView(row(pair));
        }
        TextView t = text(14, Color.WHITE);
        t.setText("Цветовая тема");
        list.addView(t);
        SeekBar hue = new SeekBar(this);
        hue.setMax(360);
        hue.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user) return;
                sp.edit().putInt("c1", Color.HSVToColor(new float[]{p, 0.85f, 1f}))
                        .putInt("c2", Color.HSVToColor(new float[]{(p + 60) % 360, 0.85f, 1f}))
                        .putInt("barMode", 3).apply();
                apply.run();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        list.addView(hue);
        list.addView(card("gear", "Все настройки", "цвета, эффекты, прозрачность", v -> {
            pageDlg.dismiss();
            AppearanceDialog.show(this, onCover ? viz.twin : viz);
        }));
    }

    private void showSettings() {
        LinearLayout list = page("Настройки приложения");
        list.addView(card("gear", "Интерфейс", "Тема, оформление", v -> AppearanceDialog.show(this, viz)));
        list.addView(card("bars", "Звук", "Эквалайзер, скорость, лимитер", v -> {
            if (svc != null) SoundDialog.show(this, svc, this);
        }));
        list.addView(card("more", "Уведомления", "Системные настройки", v -> openSystem("android.settings.APPLICATION_DETAILS_SETTINGS")));
        list.addView(card("gear", "Экономия батареи", "Чтобы музыка не выключалась", v -> openSystem("android.settings.APPLICATION_DETAILS_SETTINGS")));
        list.addView(card("radio", "Радио", "Список станций", v -> showRadio()));
        list.addView(card("more", "О приложении", "Версия 1.0", v -> showAbout()));
    }

    private void openSystem(String action) {
        startActivity(new Intent(action, Uri.parse("package:" + getPackageName())));
    }

    private void showAbout() {
        new AlertDialog.Builder(this).setTitle("ATMOS").setMessage("Музыкальный плеер и радио. Версия 1.0")
                .setPositiveButton("Закрыть", null).show();
    }

    // ---------- радио ----------

    private void playStations(List<RadioStore.Station> l, int index) {
        List<MediaItem> items = new ArrayList<>();
        for (RadioStore.Station s : l) {
            items.add(new MediaItem.Builder().setUri(s.url).setMediaId(s.url)
                    .setMediaMetadata(new MediaMetadata.Builder().setArtist(s.name).build()).build());
        }
        playItems(items, index);
    }

    private void showRadio() {
        final List<RadioStore.Station> l = radio.list();
        LinearLayout list = page("Радио");
        if (svc != null && isRadio(svc.player.getCurrentMediaItem())) {
            list.addView(card("bars", "Сейчас в эфире: " + svc.stationName, svc.nowTitle, v -> pageDlg.dismiss()));
        }
        list.addView(spread(
                icon("prev", 52, 10, v -> { if (svc != null) svc.player.seekToPreviousMediaItem(); }),
                icon("play", 60, 14, v -> {
                    if (svc == null) return;
                    if (svc.player.isPlaying()) svc.player.pause(); else svc.player.play();
                }),
                icon("next", 52, 10, v -> { if (svc != null) svc.player.seekToNextMediaItem(); })));
        for (int i = 0; i < l.size(); i++) {
            final int index = i;
            View c = card("radio", l.get(i).name, "Удерживай, чтобы удалить", v -> {
                playStations(l, index);
                pageDlg.dismiss();
            });
            c.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setMessage("Удалить " + l.get(index).name + "?")
                        .setPositiveButton("Удалить", (d, w) -> { radio.remove(index); showRadio(); })
                        .setNegativeButton("Отмена", null).show();
                return true;
            });
            list.addView(c);
        }
        list.addView(card("radio", "+ Добавить радиостанцию", "по ссылке на поток", v -> addStationDialog()));
    }

    private void addStationDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText name = new EditText(this);
        name.setHint("Название, например Хит FM");
        final EditText url = new EditText(this);
        url.setHint("Ссылка на поток, http...");
        box.addView(name);
        box.addView(url);
        new AlertDialog.Builder(this)
                .setTitle("Новая станция")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String n = name.getText().toString().trim();
                    String u = url.getText().toString().trim();
                    if (n.isEmpty() || !u.toLowerCase().startsWith("http")) {
                        Toast.makeText(this, "Нужны название и ссылка, начинающаяся с http", Toast.LENGTH_LONG).show();
                    } else {
                        radio.add(n, u);
                    }
                    showRadio();
                })
                .setNegativeButton("Отмена", (d, w) -> showRadio())
                .show();
    }

}
