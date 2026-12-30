package app.featherlauncher.helper

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import app.featherlauncher.R

class FakeHomeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_fake_home)
    }
}
