package org.shiguang.local

import android.os.Build
import android.view.ViewGroup
import android.widget.NumberPicker
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.shiguang.local.R.drawable as D

@Composable fun Ui.CustomTimer() {
    val prefs=remember { p.context.getSharedPreferences("timer",0) }
    // Editing or dismissing this sheet must leave a running timer untouched.
    val initial=remember { p.timer.minutes.takeIf { it>0 } ?: prefs.getInt("lastMinutes",15).coerceIn(1,1439) }
    var hours by remember { mutableIntStateOf(initial/60) }
    var minutes by remember { mutableIntStateOf(initial%60) }
    val total=hours*60+minutes
    Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.Center) {
        TimeWheel("小时",23,hours){ hours=it }
        Spacer(Modifier.width(32.dp))
        TimeWheel("分钟",59,minutes){ minutes=it }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Link("返回",D.ic_arrow_left){sheet="timer"}
        Button(
            enabled=total>0,
            onClick={
                prefs.edit().putInt("lastMinutes",total).apply()
                p.timer.start(total)
                sheet=""
            },
            modifier=Modifier.weight(1f).heightIn(min=50.dp),
            shape=RoundedCornerShape(16.dp),
            colors=ButtonDefaults.buttonColors(containerColor=Teal)
        ){
            Label(if(total>0)"开始定时 · $total 分钟" else "请至少选择 1 分钟",
                15,if(total>0)White else Muted,true,lines=2)
        }
    }
}

@Composable private fun TimeWheel(unit:String,max:Int,initial:Int,onChange:(Int)->Unit) {
    AndroidView(factory={ context->
        NumberPicker(context).apply {
            minValue=0
            maxValue=max
            wrapSelectorWheel=true
            value=initial
            contentDescription=unit
            descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
            if(Build.VERSION.SDK_INT>=29) setTextColor(Teal.toArgb())
            setOnValueChangedListener { _,_,value-> onChange(value) }
        }
    },modifier=Modifier.width(76.dp).height(164.dp))
    Label(unit,15,Muted,mod=Modifier.padding(start=8.dp))
}
