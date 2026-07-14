package com.example.presentation.chart

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.di.AppContainer
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.viewinterop.AndroidView
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.ValueFormatter
import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.compose.ui.graphics.toArgb
import java.text.SimpleDateFormat
import java.util.*
import com.example.data.remote.ReadingsResponse
import com.example.data.remote.ReadingPoint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChartScreen(appContainer: AppContainer, navController: NavController, deviceIdentifier: String) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var variablesMap by remember { mutableStateOf<Map<String, List<ReadingPoint>>>(emptyMap()) }
    var startTimeMs by remember { mutableLongStateOf(0L) }
    var endTimeMs by remember { mutableLongStateOf(0L) }
    
    // Parse the points into Entry lists for MPAndroidChart
    val chartDataMap = remember(variablesMap, startTimeMs) {
        variablesMap.mapValues { (_, points) ->
            val entries = ArrayList<Entry>()
            val sdfParser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            points.forEach { point ->
                try {
                    val date = sdfParser.parse(point.timestamp)
                    date?.let {
                        val minutesSinceStart = if (startTimeMs > 0) {
                            (it.time - startTimeMs) / 60000f
                        } else {
                            (it.time / 60000L).toFloat()
                        }
                        entries.add(Entry(minutesSinceStart, point.value.toFloat()))
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            entries.sortBy { it.x }
            entries
        }
    }

    LaunchedEffect(deviceIdentifier) {
        isLoading = true
        coroutineScope.launch {
            try {
                val apiService = appContainer.apiClient.apiService
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.getDefault()).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val end = Date()
                val start = Date(end.time - (24 * 60 * 60 * 1000L)) // 24 hours ago
                startTimeMs = start.time
                endTimeMs = end.time
                val response = apiService.getAggregatedReadings(
                    deviceIdentifier = deviceIdentifier,
                    startTime = sdf.format(start),
                    endTime = sdf.format(end),
                    bucket = "15m",
                    aggFunc = "avg",
                    variables = null 
                )

                if (response.isSuccessful && response.body() != null) {
                    val readingsResponse = response.body()!!
                    variablesMap = readingsResponse.variables
                } else {
                    errorMessage = "Error al obtener datos: ${response.code()}"
                }
            } catch (e: Exception) {
                errorMessage = "Error de conexión: ${e.localizedMessage}"
            } finally {
                isLoading = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gráficas: $deviceIdentifier") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Volver")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> CircularProgressIndicator()
                errorMessage != null -> Text(errorMessage ?: "Unknown error", color = MaterialTheme.colorScheme.error)
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        item {
                            Text(
                                text = "Monitor de Variables",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                            )
                        }
                        
                        if (variablesMap.isEmpty()) {
                            item {
                                Text("No hay datos disponibles.", modifier = Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(chartDataMap.entries.toList()) { (varName, entries) ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp)
                                    ) {
                                        Text(
                                            text = varName.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(bottom = 8.dp)
                                        )
                                        
                                        val primaryColor = MaterialTheme.colorScheme.primary.toArgb()
                                        val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
                                        val surfaceColor = MaterialTheme.colorScheme.surface.toArgb()
                                        
                                        AndroidView(
                                            factory = { ctx ->
                                                LineChart(ctx).apply {
                                                    description.isEnabled = false
                                                    setTouchEnabled(true)
                                                    isDragEnabled = true
                                                    isScaleXEnabled = true
                                                    isScaleYEnabled = false
                                                    setPinchZoom(true)
                                                    legend.isEnabled = false
                                                    setDrawGridBackground(false)
                                                    setNoDataText("Cargando datos...")
                                                    setNoDataTextColor(Color.GRAY)
                                                    setExtraOffsets(8f, 8f, 8f, 16f)

                                                    xAxis.apply {
                                                        position = XAxis.XAxisPosition.BOTTOM
                                                        setDrawGridLines(false)
                                                        textColor = onSurfaceVariantColor
                                                        setLabelCount(5, false)
                                                    }
                                                    
                                                    axisLeft.apply {
                                                        textColor = onSurfaceVariantColor
                                                        setDrawGridLines(true)
                                                        gridColor = onSurfaceVariantColor
                                                        gridLineWidth = 0.5f
                                                        enableGridDashedLine(15f, 10f, 0f)
                                                        setDrawAxisLine(false)
                                                    }
                                                    
                                                    axisRight.isEnabled = false
                                                }
                                            },
                                            update = { chart ->
                                                chart.xAxis.textColor = onSurfaceVariantColor
                                                chart.axisLeft.textColor = onSurfaceVariantColor
                                                chart.axisLeft.gridColor = onSurfaceVariantColor
                                                
                                                if (startTimeMs > 0L && endTimeMs > startTimeMs) {
                                                    chart.xAxis.axisMinimum = 0f
                                                    val maxMinutes = ((endTimeMs - startTimeMs) / 60000f)
                                                    chart.xAxis.axisMaximum = maxMinutes
                                                    chart.xAxis.valueFormatter = object : ValueFormatter() {
                                                        private val dateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
                                                        override fun getFormattedValue(value: Float): String {
                                                            val realTime = (value.toLong() * 60000L) + startTimeMs
                                                            return dateFormat.format(Date(realTime))
                                                        }
                                                    }
                                                }
                                                if (entries.isEmpty()) {
                                                    chart.clear()
                                                } else {
                                                    val dataSet = LineDataSet(entries, varName).apply {
                                                        color = primaryColor 
                                                        fillColor = primaryColor
                                                        fillAlpha = 60
                                                        setCircleColor(primaryColor)
                                                        circleHoleColor = surfaceColor
                                                        valueTextSize = 0f // Hide value text on points
                                                        setDrawCircles(entries.size < 40)
                                                        setDrawFilled(true)
                                                        lineWidth = 3f
                                                        circleRadius = 4f
                                                        circleHoleRadius = 2f
                                                        mode = LineDataSet.Mode.CUBIC_BEZIER // Smooth lines
                                                    }
                                                    chart.data = LineData(dataSet)
                                                    chart.invalidate()
                                                }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(260.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
