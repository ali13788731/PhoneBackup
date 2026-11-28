package ir.mrpc.probe;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class ProbeActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView t = new TextView(this);
        t.setText("Phone Backup probe");
        t.setPadding(48, 96, 48, 48);
        setContentView(t);
    }
}
