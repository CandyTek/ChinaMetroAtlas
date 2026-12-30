package cc.shinichi.bigimageviewpager;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Xi'an's newer metadata contains a diagram instead of an article with an image. */
final class NetworkDiagram {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private Canvas canvas;

    static Bitmap render(JSONObject data, long pixelBudget) throws JSONException {
        return new NetworkDiagram().draw(data.getJSONArray("lines"), data.getJSONArray("transfers"), pixelBudget);
    }

    private Bitmap draw(JSONArray lines, JSONArray transfers, long pixelBudget) throws JSONException {
        boolean first = true;
        for (int i = 0; i < lines.length(); i++) {
            JSONObject line = lines.getJSONObject(i);
            JSONArray stations = line.getJSONArray("stations");
            for (int j = 0; j < stations.length(); j++) {
                JSONObject station = stations.getJSONObject(j);
                float x = x(station), y = y(station);
                if (first) bounds.set(x, y, x, y);
                first = false;
                bounds.union(x, y);
            }
            for (String key : new String[]{"startLabel", "endLabel"}) {
                JSONObject label = line.optJSONObject(key);
                if (label != null && label.optBoolean("show")) bounds.union(x(label), y(label));
            }
        }
        if (bounds.width() < 100 || bounds.height() < 100) throw new JSONException("Empty network");
        bounds.inset(-55, -40);
        CaptureSize size = CaptureSize.calculate(bounds.width(), bounds.height(), pixelBudget);
        Bitmap map = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888);
        try {
            canvas = new Canvas(map);
            canvas.drawColor(Color.WHITE);
            canvas.scale(size.width / bounds.width(), size.height / bounds.height());
            canvas.translate(-bounds.left, -bounds.top);
            for (int i = 0; i < lines.length(); i++) drawTrack(lines.getJSONObject(i));
            for (int i = 0; i < lines.length(); i++) {
                JSONObject line = lines.getJSONObject(i);
                JSONArray stations = line.getJSONArray("stations");
                for (int j = 0; j < stations.length(); j++) {
                    JSONObject station = stations.getJSONObject(j);
                    if (!station.optBoolean("isTransfer")) {
                        drawStop(station, color(line, "color", Color.GRAY), (float) line.optDouble("fontSize", 8), false);
                    }
                }
                drawBadge(line.optJSONObject("startLabel"));
                drawBadge(line.optJSONObject("endLabel"));
            }
            for (int i = 0; i < transfers.length(); i++) {
                drawStop(transfers.getJSONObject(i), 0xff314451, 8.5f, true);
            }
            return map;
        } catch (JSONException | RuntimeException | OutOfMemoryError error) {
            map.recycle();
            throw error;
        }
    }

    private void drawTrack(JSONObject line) throws JSONException {
        Map<String, JSONObject> stops = new HashMap<>();
        JSONArray stations = line.getJSONArray("stations");
        for (int i = 0; i < stations.length(); i++) {
            JSONObject stop = stations.getJSONObject(i);
            stops.put(stop.getString("stationId"), stop);
        }
        JSONArray segments = line.getJSONArray("segments");
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth((float) line.getJSONObject("track").optDouble("width", 3));
        int lineColor = color(line, "color", Color.GRAY);
        for (int i = 0; i < segments.length(); i++) {
            JSONObject segment = segments.getJSONObject(i);
            JSONObject start = stops.get(segment.getString("from"));
            JSONObject end = stops.get(segment.getString("to"));
            if (start == null || end == null) throw new JSONException("Unknown station");
            paint.setColor(start.optBoolean("isOpened", true) && end.optBoolean("isOpened", true)
                    ? lineColor : color(line, "unopenedColor", Color.LTGRAY));
            Path path = new Path();
            path.moveTo(x(start), y(start));
            JSONArray points = segment.getJSONArray("controlPoints");
            String type = segment.getString("type");
            if ("cubic".equals(type)) {
                JSONObject a = points.getJSONObject(0), b = points.getJSONObject(1);
                path.cubicTo(x(a), y(a), x(b), y(b), x(end), y(end));
            } else if ("quadratic".equals(type)) {
                JSONObject a = points.getJSONObject(0);
                path.quadTo(x(a), y(a), x(end), y(end));
            } else {
                for (int p = 0; p < points.length(); p++) {
                    JSONObject a = points.getJSONObject(p);
                    path.lineTo(x(a), y(a));
                }
                path.lineTo(x(end), y(end));
            }
            canvas.drawPath(path, paint);
        }
    }

    private void drawStop(JSONObject stop, int line, float size, boolean transfer) throws JSONException {
        float x = x(stop), y = y(stop);
        float radius = transfer ? 5 : 3;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(line);
        canvas.drawCircle(x, y, radius, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(x, y, radius - 1.4f, paint);
        if (transfer) {
            paint.setColor(line);
            canvas.drawCircle(x, y, 1.6f, paint);
        }
        JSONObject label = stop.getJSONObject("label");
        String direction = label.getString("direction");
        String name = stop.getString("name");
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        float offset = (float) label.optDouble("offset", 5);
        if ("left".equals(direction) || direction.endsWith("w")) {
            x -= radius + offset;
            paint.setTextAlign(Paint.Align.RIGHT);
        } else if ("right".equals(direction) || direction.endsWith("e")) {
            x += radius + offset;
            paint.setTextAlign(Paint.Align.LEFT);
        }
        if ("up".equals(direction) || direction.startsWith("n")) y -= radius + offset + size / 2;
        if ("down".equals(direction) || direction.startsWith("s")) y += radius + offset + size / 2;
        y -= (paint.descent() + paint.ascent()) / 2;
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(1.4f);
        canvas.drawText(name, x, y, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color(label, "color", 0xff20292f));
        canvas.drawText(name, x, y, paint);
    }

    private void drawBadge(JSONObject badge) throws JSONException {
        if (badge == null || !badge.optBoolean("show")) return;
        float x = x(badge), y = y(badge), r = (float) badge.optDouble("radius", 12);
        String text = badge.getString("text");
        paint.setTextSize((float) badge.optDouble("fontSize", 14));
        float w = Math.max(r, paint.measureText(text) / 2 + 3);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color(badge, "bgColor", Color.GRAY));
        canvas.drawRoundRect(x - w, y - r, x + w, y + r, r, r, paint);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(color(badge, "textColor", Color.WHITE));
        canvas.drawText(text, x, y - (paint.descent() + paint.ascent()) / 2, paint);
    }

    private static int color(JSONObject data, String key, int fallback) {
        try { return Color.parseColor(data.optString(key)); }
        catch (IllegalArgumentException e) { return fallback; }
    }

    private static float x(JSONObject p) throws JSONException { return (float) p.getDouble("x"); }
    private static float y(JSONObject p) throws JSONException { return (float) p.getDouble("y"); }
}
