package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup;
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.List;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.schedulers.Schedulers;

import static com.liskovsoft.smartyoutubetv2.tv.ui.ondemand.DemandStyle.*;

final class DemandComments extends LinearLayout {
    private final TextView status;
    private final LinearLayout entries;
    private final TextView more;
    private Disposable request;
    private String videoId;
    private String nextPage;

    DemandComments(Activity activity, Runnable close) {
        super(activity);
        setOrientation(VERTICAL);
        setBackground(surface(activity, DARK, BORDER));
        int padding = dp(activity, 16);
        setPadding(padding, padding, padding, padding);
        TextView title = text(activity, "Comments", 24, WHITE);
        addView(title);
        status = text(activity, "", 16, MUTED);
        addView(status);
        ScrollView scroll = new ScrollView(activity);
        scroll.setFocusable(false);
        entries = column(activity);
        scroll.addView(entries, new FrameLayout.LayoutParams(-1, -2));
        addView(scroll, new LayoutParams(-1, 0, 1));
        more = action(activity, "Load more", () -> load(nextPage));
        addView(more, new LayoutParams(-1, -2));
        TextView back = action(activity, "Close Comments", close);
        LayoutParams closeSize = new LayoutParams(-1, -2);
        closeSize.topMargin = dp(activity, 5);
        addView(back, closeSize);
        setVisibility(GONE);
    }

    void open(String id) {
        hide();
        videoId = id;
        setVisibility(VISIBLE);
        getChildAt(getChildCount() - 1).requestFocus();
        setTranslationX(getWidth() > 0 ? getWidth() : dp(getContext(), 420));
        animate().translationX(0).setDuration(220).start();
        load(null);
    }

    void hide() {
        animate().cancel();
        if (request != null) request.dispose();
        request = null;
        nextPage = null;
        entries.removeAllViews();
        setVisibility(GONE);
    }

    private void load(String page) {
        if (request != null) request.dispose();
        status.setText("Loading comments…");
        more.setVisibility(GONE);
        ServiceManager service = YouTubeServiceManager.instance();
        Observable<CommentGroup> comments = TextUtils.isEmpty(page)
                ? Observable.defer(() -> service.getMediaItemService().getMetadataObserve(videoId))
                        .take(1)
                        .flatMap(metadata -> TextUtils.isEmpty(metadata.getCommentsKey()) ? Observable.empty()
                                : service.getCommentsService().getCommentsObserve(metadata.getCommentsKey()))
                : Observable.defer(() -> service.getCommentsService().getCommentsObserve(page));
        request = comments.subscribeOn(Schedulers.io()).timeout(20, TimeUnit.SECONDS).take(1)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::append, error -> {
                    status.setText("Couldn’t load comments.");
                    more.setText("Retry");
                    more.setVisibility(VISIBLE);
                }, () -> status.setText(entries.getChildCount() == 0 ? "No comments available." : ""));
    }

    private void append(CommentGroup group) {
        List<CommentItem> comments = group.getComments();
        View first = null;
        if (comments != null) {
            for (CommentItem comment : comments) {
                if (comment == null || TextUtils.isEmpty(comment.getMessage())) continue;
                LinearLayout row = column(getContext());
                int pad = dp(getContext(), 8);
                row.setPadding(pad, pad, pad, pad);
                focusSurface(row, false);
                String author = comment.getAuthorName();
                String date = comment.getPublishedDate();
                String heading = TextUtils.isEmpty(author) ? "YouTube viewer" : author;
                if (!TextUtils.isEmpty(date)) heading += "  ·  " + date;
                TextView byline = text(getContext(), heading, 15, YELLOW);
                byline.setGravity(Gravity.START);
                row.addView(byline);
                row.addView(text(getContext(), comment.getMessage(), 17, WHITE));
                LayoutParams slot = new LayoutParams(-1, -2);
                slot.bottomMargin = dp(getContext(), 5);
                entries.addView(row, slot);
                if (first == null) first = row;
            }
        }
        if (first != null) first.requestFocus();
        nextPage = group.getNextCommentsKey();
        more.setText("Load more");
        more.setVisibility(TextUtils.isEmpty(nextPage) ? GONE : VISIBLE);
    }
}
