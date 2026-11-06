package com.barohelp.app.dev

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 개발 빌드 전용의 되돌릴 수 있는 조작 화면. 외부 앱처럼 관찰하기 위해 별도 태스크로 연다.
 * 실제 예매·결제와 연결되지 않으며 개인정보를 표시하지 않는다.
 */
class TestTargetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Scaffold { contentPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TestTargetContent()
                    }
                }
            }
        }
    }
}

@Composable
private fun TestTargetContent() {
    var destination by rememberSaveable { mutableStateOf<String?>(null) }
    var departure by rememberSaveable { mutableStateOf<String?>(null) }
    var passengers by rememberSaveable { mutableIntStateOf(1) }
    var searched by rememberSaveable { mutableStateOf(false) }

    Text("개발용 테스트 화면", style = MaterialTheme.typography.titleLarge)
    if (searched) {
        Text(TestTargetLabels.RESULT, style = MaterialTheme.typography.headlineMedium)
        Text(TestTargetLabels.destination(destination))
        Text(TestTargetLabels.departure(departure))
        Text(TestTargetLabels.passengers(passengers))
        OutlinedButton(
            onClick = {
                destination = null
                departure = null
                passengers = 1
                searched = false
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(TestTargetLabels.RESET)
        }
        return
    }
    Text(TestTargetLabels.destination(destination), style = MaterialTheme.typography.titleMedium)
    listOf("대전", "부산").forEach { name ->
        OutlinedButton(onClick = { destination = name }, modifier = Modifier.fillMaxWidth()) {
            Text(name)
        }
    }
    Text(TestTargetLabels.departure(departure), style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TestTargetLabels.DEPARTURES.forEach { name ->
            OutlinedButton(onClick = { departure = name }, modifier = Modifier.weight(1f)) {
                Text(name)
            }
        }
    }
    Text(TestTargetLabels.passengers(passengers), style = MaterialTheme.typography.titleMedium)
    OutlinedButton(
        onClick = { if (passengers > 1) passengers-- },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(TestTargetLabels.REMOVE_PASSENGER)
    }
    OutlinedButton(
        onClick = { if (passengers < 4) passengers++ },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(TestTargetLabels.ADD_PASSENGER)
    }
    Button(onClick = { searched = true }, modifier = Modifier.fillMaxWidth()) {
        Text(TestTargetLabels.SEARCH)
    }
}
