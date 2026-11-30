package com.chguard.lochat.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chguard.lochat.android.R
import com.chguard.lochat.android.data.model.AuthFlowState
import com.chguard.lochat.android.data.model.LoginFlowStep
import com.chguard.lochat.android.data.model.PlatformProfile
import com.chguard.lochat.android.ui.AuthEntryMode
import com.chguard.lochat.android.ui.AuthUiState

@Composable
fun AuthScreen(
    uiState: AuthUiState,
    onWorkspaceChange: (String) -> Unit,
    onPlatformModeChange: (PlatformProfile) -> Unit,
    onEntryModeChange: (AuthEntryMode) -> Unit,
    onEmailChange: (String) -> Unit,
    onPhoneCountryChange: (String) -> Unit,
    onPhoneChange: (String) -> Unit,
    onDirectUsernameChange: (String) -> Unit,
    onDirectPasswordChange: (String) -> Unit,
    onDirectTokenChange: (String) -> Unit,
    onSubmitInitial: () -> Unit,
    onStepInputChange: (String) -> Unit,
    onSubmitStep: () -> Unit,
    onForgotPassword: () -> Unit,
    onResendOtp: () -> Unit,
    onSkipRecoveryKey: () -> Unit,
    onBackToStart: () -> Unit,
) {
    var showServerEditor by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(16.dp))

            // Brand Header
            Image(
                painter = painterResource(id = R.drawable.lochat_logo),
                contentDescription = "LỏChat",
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(18.dp)),
            )

            Spacer(Modifier.height(16.dp))

            Text(
                text = "LỏChat",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = "Nhắn tin mã hóa đầu cuối trên nền tảng Matrix",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(28.dp))

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                AnimatedContent(
                    targetState = uiState.activeFlow,
                    label = "auth_step_transition",
                ) { activeFlow ->
                    if (activeFlow == null) {
                        InitialAuthForm(
                            uiState = uiState,
                            showServerEditor = showServerEditor,
                            onToggleServerEditor = { showServerEditor = !showServerEditor },
                            onWorkspaceChange = onWorkspaceChange,
                            onPlatformModeChange = onPlatformModeChange,
                            onEntryModeChange = onEntryModeChange,
                            onEmailChange = onEmailChange,
                            onPhoneCountryChange = onPhoneCountryChange,
                            onPhoneChange = onPhoneChange,
                            onDirectUsernameChange = onDirectUsernameChange,
                            onDirectPasswordChange = onDirectPasswordChange,
                            onDirectTokenChange = onDirectTokenChange,
                            onSubmitInitial = onSubmitInitial,
                        )
                    } else {
                        MultiStepVerificationForm(
                            flow = activeFlow,
                            uiState = uiState,
                            onStepInputChange = onStepInputChange,
                            onSubmitStep = onSubmitStep,
                            onForgotPassword = onForgotPassword,
                            onResendOtp = onResendOtp,
                            onSkipRecoveryKey = onSkipRecoveryKey,
                            onBackToStart = onBackToStart,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InitialAuthForm(
    uiState: AuthUiState,
    showServerEditor: Boolean,
    onToggleServerEditor: () -> Unit,
    onWorkspaceChange: (String) -> Unit,
    onPlatformModeChange: (PlatformProfile) -> Unit,
    onEntryModeChange: (AuthEntryMode) -> Unit,
    onEmailChange: (String) -> Unit,
    onPhoneCountryChange: (String) -> Unit,
    onPhoneChange: (String) -> Unit,
    onDirectUsernameChange: (String) -> Unit,
    onDirectPasswordChange: (String) -> Unit,
    onDirectTokenChange: (String) -> Unit,
    onSubmitInitial: () -> Unit,
) {
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var showToken by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Đăng nhập tài khoản",
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton(onClick = onToggleServerEditor) {
                Icon(
                    imageVector = Icons.Rounded.Dns,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                val hostDisplay = uiState.workspaceUrl.removePrefix("https://").removePrefix("http://")
                val platformBadge = if (uiState.platformMode == PlatformProfile.AUTO) {
                    "Auto (${uiState.activePlatform.shortLabel})"
                } else {
                    uiState.platformMode.shortLabel
                }
                Text(
                    text = "$hostDisplay · $platformBadge",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        if (showServerEditor) {
            OutlinedTextField(
                value = uiState.workspaceUrl,
                onValueChange = onWorkspaceChange,
                label = { Text("Máy chủ Homeserver", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Giả lập nền tảng đăng nhập (tránh M_PLATFORM_NOT_ALLOW):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlatformProfile.entries.forEach { profile ->
                        FilterChip(
                            selected = uiState.platformMode == profile,
                            onClick = { onPlatformModeChange(profile) },
                            label = { Text(profile.shortLabel) },
                        )
                    }
                }
            }
        }

        // Login Mode Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = uiState.entryMode == AuthEntryMode.EMAIL,
                onClick = { onEntryModeChange(AuthEntryMode.EMAIL) },
                label = { Text("Email") },
                leadingIcon = {
                    Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )
            FilterChip(
                selected = uiState.entryMode == AuthEntryMode.PHONE,
                onClick = { onEntryModeChange(AuthEntryMode.PHONE) },
                label = { Text("SĐT") },
                leadingIcon = {
                    Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )
            FilterChip(
                selected = uiState.entryMode == AuthEntryMode.DIRECT_TOKEN_OR_MATRIX,
                onClick = { onEntryModeChange(AuthEntryMode.DIRECT_TOKEN_OR_MATRIX) },
                label = { Text("Token / Matrix") },
                leadingIcon = {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                },
            )
        }

        if (!uiState.errorMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = uiState.errorMessage,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        when (uiState.entryMode) {
            AuthEntryMode.EMAIL -> {
                OutlinedTextField(
                    value = uiState.emailInput,
                    onValueChange = onEmailChange,
                    label = { Text("Email đăng nhập", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("ten@congty.com", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmitInitial() }),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
            }

            AuthEntryMode.PHONE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = uiState.phoneCountryIso,
                        onValueChange = { if (it.length <= 3) onPhoneCountryChange(it) },
                        label = { Text("Mã", maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier.width(84.dp),
                        shape = RoundedCornerShape(14.dp),
                    )
                    OutlinedTextField(
                        value = uiState.phoneInput,
                        onValueChange = onPhoneChange,
                        label = { Text("Số điện thoại", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("0912345678", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onSubmitInitial() }),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }

            AuthEntryMode.DIRECT_TOKEN_OR_MATRIX -> {
                Text(
                    text = "Nhập Access Token hoặc tài khoản Matrix:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = uiState.directAccessToken,
                    onValueChange = onDirectTokenChange,
                    label = { Text("Access Token (tùy chọn)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("syt_...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )

                if (uiState.directAccessToken.isBlank()) {
                    OutlinedTextField(
                        value = uiState.directUsername,
                        onValueChange = onDirectUsernameChange,
                        label = { Text("Tài khoản (@user:lochat.com)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    OutlinedTextField(
                        value = uiState.directPassword,
                        onValueChange = onDirectPasswordChange,
                        label = { Text("Mật khẩu", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onSubmitInitial() }),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Button(
            onClick = onSubmitInitial,
            enabled = !uiState.isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            if (uiState.isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
                Text("Đang kết nối...")
            } else {
                Text(
                    text = "Tiếp tục",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun MultiStepVerificationForm(
    flow: AuthFlowState,
    uiState: AuthUiState,
    onStepInputChange: (String) -> Unit,
    onSubmitStep: () -> Unit,
    onForgotPassword: () -> Unit,
    onResendOtp: () -> Unit,
    onSkipRecoveryKey: () -> Unit,
    onBackToStart: () -> Unit,
) {
    var showSecret by rememberSaveable(flow.nextStep) { mutableStateOf(false) }

    val (stepTitle, stepSubtitle, fieldLabel, isSecretField) = when (flow.nextStep) {
        LoginFlowStep.PASSWORD -> Quadruple(
            "Nhập mật khẩu",
            flow.displayName.ifBlank { flow.email.ifBlank { flow.userId } },
            "Mật khẩu tài khoản",
            true
        )
        LoginFlowStep.VERIFY_OTP, LoginFlowStep.REQUEST_OTP -> Quadruple(
            "Xác thực mã OTP",
            if (flow.address.isNotBlank()) "Mã xác nhận đã được gửi tới ${flow.address}" else "Nhập mã OTP được gửi tới email/SĐT của bạn",
            "Mã OTP",
            false
        )
        LoginFlowStep.VERIFY_TWO_FACTOR, LoginFlowStep.SETUP_TWO_FACTOR -> Quadruple(
            "Xác thực 2 lớp (2FA)",
            "Mở ứng dụng Authenticator và nhập mã 6 chữ số",
            "Mã Authenticator 6 số",
            false
        )
        LoginFlowStep.VERIFY_YUBIKEY, LoginFlowStep.SETUP_YUBIKEY -> Quadruple(
            "Xác thực khóa cứng YubiKey",
            "Cắm khóa YubiKey qua cổng USB-C / NFC và chạm vào cảm biến để điền chuỗi OTP",
            "Chuỗi YubiKey OTP",
            true
        )
        LoginFlowStep.RESTORE_KEYS, LoginFlowStep.VERIFY_KEYS -> Quadruple(
            "Khôi phục khóa mã hóa E2EE",
            "Nhập Khóa khôi phục bảo mật (Recovery Key) để đọc tin nhắn mã hóa đầu cuối",
            "Recovery Key (Es...)",
            false
        )
        LoginFlowStep.VERIFY_RESET_PASSWORD, LoginFlowStep.RESET_PASSWORD -> Quadruple(
            "Đặt lại mật khẩu — Bước OTP",
            "Nhập mã OTP khôi phục mật khẩu vừa được gửi cho bạn",
            "Mã OTP khôi phục",
            false
        )
        LoginFlowStep.UPDATE_PASSWORD -> Quadruple(
            "Tạo mật khẩu mới",
            "Nhập mật khẩu mới cho tài khoản LoChat của bạn",
            "Mật khẩu mới",
            true
        )
        else -> Quadruple(
            "Xác thực bổ sung (${flow.nextStep.wireName})",
            flow.email.ifBlank { flow.userId },
            "Giá trị xác thực",
            false
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBackToStart, modifier = Modifier.size(36.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text(text = stepTitle, style = MaterialTheme.typography.titleLarge)
                if (stepSubtitle.isNotBlank()) {
                    Text(
                        text = stepSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (!uiState.errorMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = uiState.errorMessage,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (!flow.secretKey2Fa.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Khóa thiết lập Google Authenticator:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = flow.secretKey2Fa,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        OutlinedTextField(
            value = uiState.stepInput,
            onValueChange = onStepInputChange,
            label = { Text(fieldLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = flow.nextStep != LoginFlowStep.RESTORE_KEYS && flow.nextStep != LoginFlowStep.VERIFY_KEYS,
            visualTransformation = if (isSecretField && !showSecret) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            leadingIcon = {
                Icon(
                    imageVector = if (isSecretField) Icons.Rounded.Lock else Icons.Rounded.Shield,
                    contentDescription = null,
                )
            },
            trailingIcon = if (isSecretField) {
                {
                    IconButton(onClick = { showSecret = !showSecret }) {
                        Icon(
                            imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                        )
                    }
                }
            } else null,
            keyboardOptions = KeyboardOptions(
                keyboardType = when (flow.nextStep) {
                    LoginFlowStep.VERIFY_OTP, LoginFlowStep.VERIFY_TWO_FACTOR -> KeyboardType.Number
                    LoginFlowStep.PASSWORD, LoginFlowStep.UPDATE_PASSWORD -> KeyboardType.Password
                    else -> KeyboardType.Text
                },
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onSubmitStep() }),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )

        Button(
            onClick = onSubmitStep,
            enabled = !uiState.isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            if (uiState.isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
                Text("Đang xác thực...")
            } else {
                Text("Xác nhận", style = MaterialTheme.typography.titleMedium)
            }
        }

        if (flow.nextStep == LoginFlowStep.PASSWORD) {
            TextButton(
                onClick = onForgotPassword,
                enabled = !uiState.isBusy,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Quên mật khẩu?")
            }
        }

        if (flow.nextStep == LoginFlowStep.VERIFY_OTP || flow.nextStep == LoginFlowStep.VERIFY_RESET_PASSWORD) {
            TextButton(
                onClick = onResendOtp,
                enabled = !uiState.isBusy && uiState.otpCountdownSeconds == 0,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    if (uiState.otpCountdownSeconds > 0) {
                        "Gửi lại mã OTP (${uiState.otpCountdownSeconds}s)"
                    } else {
                        "Gửi lại mã OTP"
                    }
                )
            }
        }

        if ((flow.nextStep == LoginFlowStep.RESTORE_KEYS || flow.nextStep == LoginFlowStep.VERIFY_KEYS) &&
            !flow.loginToken.isNullOrBlank()
        ) {
            OutlinedButton(
                onClick = onSkipRecoveryKey,
                enabled = !uiState.isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Vào ứng dụng trước (nhập khóa sau)")
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
