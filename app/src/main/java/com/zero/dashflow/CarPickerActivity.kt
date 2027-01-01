package com.zero.dashflow

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/** Large preview with paint colours on the left, the car library on the right. */
class CarPickerActivity : ThemedActivity() {
    private lateinit var settings: Settings
    private val executor = Executors.newSingleThreadExecutor()
    private val thumbs = LruCache<String, CarArt>(40)
    private lateinit var preview: CarView
    private lateinit var paints: LinearLayout
    private lateinit var makes: LinearLayout
    private lateinit var grid: GridView
    private var cars: List<Car> = emptyList()
    private var make: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(applicationContext)
        preview = car()
        paints = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        makes = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        grid = GridView(this).apply {
            numColumns = 2
            verticalSpacing = dp(12)
            horizontalSpacing = dp(12)
            isVerticalScrollBarEnabled = false
            setSelector(R.drawable.row_ripple)
            setOnItemClickListener { _, _, position, _ -> choose(shown()[position]) }
        }

        val back = ImageButton(this, null, 0, R.style.IconButton).apply {
            setImageResource(R.drawable.ic_back)
            contentDescription = getString(R.string.back)
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            setText(R.string.choose_car)
            textSize = 26f
            typeface = resources.getFont(R.font.figtree_light)
            setTextColor(getColor(R.color.text_primary))
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(back, LinearLayout.LayoutParams(dp(56), dp(56)))
            addView(title)
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(preview, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
            addView(scroller(paints), LinearLayout.LayoutParams(-1, dp(72)))
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(scroller(makes), LinearLayout.LayoutParams(-1, dp(56)))
            addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        }
        setContentView(LinearLayout(this).apply {
            background = AmbientDrawable(night, Ambient.of(settings).color(night))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(left, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(20) })
            addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        })

        executor.execute {
            val all = CarLibrary.cars(this)
            runOnUiThread {
                cars = all
                showMakes()
                grid.adapter = adapter
            }
        }
        refresh()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun shown() = cars.filter { make == null || it.make == make }

    private fun choose(car: Car) {
        settings.carId = car.id
        settings.carColor = 0
        settings.ownPicture = false
        refresh()
        adapter.notifyDataSetChanged()
    }

    private fun refresh() {
        executor.execute {
            val car = CarLibrary.selected(this, settings)
            val picture = CarLibrary.art(this, settings)
            val logo = CarLibrary.logo(this, CarLibrary.brandKey(car, settings))
            runOnUiThread {
                preview.show(picture, logo, if (settings.ownPicture) "" else car.title)
                showPaints(car)
            }
        }
    }

    private fun showMakes() {
        makes.removeAllViews()
        (listOf<String?>(null) + cars.map { it.make }.distinct().sorted()).forEach { name ->
            val chip = TextView(this).apply {
                text = name ?: "All"
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(dp(18), 0, dp(18), 0)
                setBackgroundResource(R.drawable.chip)
                val on = name == make
                background.mutate().setTint(
                    getColor(if (on) R.color.text_primary else R.color.surface_alt),
                )
                setTextColor(getColor(if (on) R.color.background else R.color.text_primary))
                setOnClickListener {
                    make = name
                    showMakes()
                    adapter.notifyDataSetChanged()
                    grid.setSelection(0)
                }
            }
            makes.addView(chip, LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(8) })
        }
    }

    private fun showPaints(car: Car) {
        paints.removeAllViews()
        if (settings.ownPicture) return
        (listOf(0 to "Factory") + PAINTS).forEach { (color, name) ->
            val swatch = View(this).apply {
                contentDescription = name
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (color == 0) car.factoryColor else color)
                    val on = settings.carColor == color
                    setStroke(
                        dp(if (on) 3 else 1),
                        getColor(if (on) R.color.accent else R.color.text_secondary),
                    )
                }
                setOnClickListener {
                    settings.carColor = color
                    refresh()
                }
                pressable()
            }
            paints.addView(
                swatch,
                LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) },
            )
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown().size
        override fun getItem(position: Int) = shown()[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val car = getItem(position)
            val cell = convertView as? LinearLayout ?: createCell()
            val picture = cell.getChildAt(0) as CarView
            (cell.getChildAt(1) as TextView).text =
                listOf(car.title, car.years).filter(String::isNotEmpty).joinToString("\n")
            cell.tag = car.id
            val ready = thumbs.get(car.id)
            picture.show(ready, null, "")
            if (ready == null) {
                executor.execute {
                    val art = CarArt(
                        CarLibrary.picture(this@CarPickerActivity, car, 0, 4), car.lamps,
                    )
                    runOnUiThread {
                        thumbs.put(car.id, art)
                        if (cell.tag == car.id) picture.show(art, null, "")
                    }
                }
            }
            return cell
        }

        private fun createCell() = LinearLayout(this@CarPickerActivity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.card)
            clipToOutline = true
            addView(car(), LinearLayout.LayoutParams(-1, dp(104)))
            addView(TextView(context).apply {
                textSize = 14f
                setLines(2)
                setTextColor(getColor(R.color.text_primary))
                setPadding(dp(14), dp(8), dp(14), dp(10))
            })
        }
    }

    private fun car() = CarView(this, null).also {
        it.night = night
        it.ambient = Ambient.of(settings).color(night)
    }

    private fun scroller(content: View) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(content, ViewGroup.LayoutParams(-2, -1))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        val PAINTS = listOf(
            0xFFF2F2F0.toInt() to "White",
            0xFFB9BCC1.toInt() to "Silver",
            0xFF5A5E65.toInt() to "Grey",
            0xFF17181B.toInt() to "Black",
            0xFFA3141F.toInt() to "Red",
            0xFF1D3F8C.toInt() to "Blue",
            0xFF0F5B52.toInt() to "Teal",
            0xFF3D4A35.toInt() to "Green",
            0xFFC9A36A.toInt() to "Gold",
            0xFFD9601F.toInt() to "Orange",
        )
    }
}
