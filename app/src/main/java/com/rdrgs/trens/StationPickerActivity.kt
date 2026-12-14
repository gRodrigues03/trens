package com.rdrgs.trens

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SectionIndexer
import android.widget.TextView
import java.text.Normalizer
import kotlin.math.abs

class StationPickerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val names = intent.getStringArrayListExtra("stations")
        if (names.isNullOrEmpty()) {
            finish()
            return
        }
        val title = intent.getStringExtra("title").orEmpty()
        val selected = intent.getStringExtra("selected")

        val isRound = resources.configuration.isScreenRound
        val dm = resources.displayMetrics
        val d = dm.density
        val hPad = if (isRound) (dm.widthPixels * 0.04f).toInt() else (12 * d).toInt()
        val topPad = if (isRound) (dm.heightPixels * 0.06f).toInt() else (12 * d).toInt()
        val botPad = if (isRound) (dm.heightPixels * 0.18f).toInt() else (16 * d).toInt()

        val header = TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(0xFFEEEEEE.toInt())
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(hPad, topPad, hPad, (6 * d).toInt())
        }

        val list = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            clipToPadding = false
            setPadding(hPad, (4 * d).toInt(), hPad, botPad)
            divider = ColorDrawable(0)
            dividerHeight = (6 * d).toInt()
            selector = ColorDrawable(0)
            overScrollMode = View.OVER_SCROLL_NEVER
            isFastScrollEnabled = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF000000.toInt())
            addView(header)
            addView(list)
        }
        setContentView(root)

        if (!isRound && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { _, wi ->
                val bars = wi.getInsets(WindowInsets.Type.systemBars())
                header.setPadding(hPad + bars.left, topPad + bars.top, hPad + bars.right, (6 * d).toInt())
                list.setPadding(hPad + bars.left, (4 * d).toInt(), hPad + bars.right, botPad + bars.bottom)
                wi
            }
        }

        fun applyListFisheye() {
            val cy = list.height * 0.5f
            if (cy <= 0f) return
            for (i in 0 until list.childCount) {
                val child = list.getChildAt(i)
                val ch = child.height.toFloat()
                if (ch <= 0f) continue
                val centerY = child.top + ch * 0.5f
                val t = (abs(centerY - cy) / cy).coerceIn(0f, 1f)
                val scale = 1f - 0.28f * t * t
                child.pivotX = child.width * 0.5f
                child.pivotY = ch * 0.5f
                child.scaleX = scale
                child.scaleY = scale
                child.alpha = 1f - 0.45f * t * t
            }
        }

        list.adapter = StationAdapter(names, selected, d, isRound)

        val idx = names.indexOfFirst { it.equals(selected, ignoreCase = true) }
        if (idx >= 0) {
            list.setSelectionFromTop(idx, (dm.heightPixels * 0.30f).toInt())
        }

        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {}
            override fun onScroll(
                view: AbsListView?,
                firstVisibleItem: Int,
                visibleItemCount: Int,
                totalItemCount: Int
            ) {
                applyListFisheye()
            }
        })
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyListFisheye() }

        list.setOnItemClickListener { _, _, pos, _ ->
            setResult(RESULT_OK, Intent().putExtra("station", names[pos]))
            finish()
        }

        list.setOnGenericMotionListener { _, ev ->
            if ((ev.action == MotionEvent.ACTION_SCROLL) &&
                ev.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
            ) {
                val delta = (-ev.getAxisValue(MotionEvent.AXIS_SCROLL) * (48 * d)).toInt()
                list.scrollListBy(delta)
                true
            } else {
                false
            }
        }
        list.requestFocus()
    }

    private class StationAdapter(
        private val items: List<String>,
        private val selected: String?,
        private val d: Float,
        private val isRound: Boolean
    ) : BaseAdapter(), SectionIndexer {
        private val sections: Array<Any>
        private val posForSec: IntArray
        private val secForPos = IntArray(items.size)

        init {
            val secList = ArrayList<Any>()
            val posList = ArrayList<Int>()
            var last = ""
            for (i in items.indices) {
                val ch = Normalizer.normalize(items[i].take(1), Normalizer.Form.NFD)[0].uppercaseChar().toString()
                if (ch != last) {
                    last = ch
                    secList.add(ch)
                    posList.add(i)
                }
                secForPos[i] = secList.size - 1
            }
            sections = secList.toTypedArray()
            posForSec = posList.toIntArray()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): String = items[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getSections(): Array<Any> = sections
        override fun getPositionForSection(sectionIndex: Int): Int =
            posForSec[sectionIndex.coerceIn(0, posForSec.lastIndex)]
        override fun getSectionForPosition(position: Int): Int =
            secForPos[position.coerceIn(0, secForPos.lastIndex)]

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tv = (convertView as? TextView) ?: TextView(parent.context).apply {
                textSize = 15f
                minHeight = (46 * d).toInt()
                gravity = if (isRound) Gravity.CENTER else Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                val pH = (12 * d).toInt()
                val pV = (10 * d).toInt()
                setPadding(pH, pV, pH, pV)
            }
            val name = items[position]
            val isSelected = name.equals(selected, ignoreCase = true)
            tv.text = name
            tv.setTextColor(if (isSelected) 0xFFFBBF24.toInt() else 0xFFEEEEEE.toInt())
            tv.setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
            return tv
        }
    }
}
