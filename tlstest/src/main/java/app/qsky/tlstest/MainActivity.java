package app.qsky.tlstest;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * One screen: run the HTTPS checks, show the report, copy or share it.
 * Q10 keyboard shortcuts: R = run, C = copy, S = share.
 */
public class MainActivity extends Activity {

    private TextView report;
    private ScrollView scroll;
    private Button runButton;
    private final StringBuilder text = new StringBuilder();
    private boolean running;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        report = (TextView) findViewById(R.id.report);
        scroll = (ScrollView) findViewById(R.id.scroll);
        runButton = (Button) findViewById(R.id.run);

        runButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runTests();
            }
        });
        findViewById(R.id.copy).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyReport();
            }
        });
        findViewById(R.id.share).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareReport();
            }
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_R:
                runTests();
                return true;
            case KeyEvent.KEYCODE_C:
                copyReport();
                return true;
            case KeyEvent.KEYCODE_S:
                shareReport();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    private void runTests() {
        if (running) {
            return;
        }
        running = true;
        runButton.setEnabled(false);
        text.setLength(0);
        report.setText("");

        final TlsProbe probe = new TlsProbe(this, new TlsProbe.Listener() {
            @Override
            public void line(final String line) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        append(line);
                    }
                });
            }
        });

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    probe.run();
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            append("CRASH: " + TlsProbe.describe(t));
                        }
                    });
                } finally {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            running = false;
                            runButton.setEnabled(true);
                        }
                    });
                }
            }
        }, "qsky-tls-probe").start();
    }

    private void append(String line) {
        text.append(line).append('\n');
        report.setText(text);
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private String reportText() {
        return text.length() > 0 ? text.toString() : report.getText().toString();
    }

    private void copyReport() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("QSky TLS report", reportText()));
        Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show();
    }

    private void shareReport() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "QSky TLS report");
        send.putExtra(Intent.EXTRA_TEXT, reportText());
        startActivity(Intent.createChooser(send, "Share report"));
    }
}
