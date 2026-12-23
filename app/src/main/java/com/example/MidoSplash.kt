package com.example
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
@Composable
fun MidoSplash(content: @Composable () -> Unit) {
var showSplash by remember { mutableStateOf(true) }
LaunchedEffect(Unit) { delay(2000); showSplash = false }
Box(modifier = Modifier.fillMaxSize()) {
content()
AnimatedVisibility(visible = showSplash, exit = fadeOut()) {
Box(modifier = Modifier.fillMaxSize().background(Color.White).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showSplash = false }, contentAlignment = Alignment.Center) {
Image(painter = painterResource(id = R.drawable.mido_logo), contentDescription = "MIDO STUDIO", modifier = Modifier.size(260.dp), contentScale = ContentScale.Fit)
}
}
}
}
