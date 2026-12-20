param([Parameter(Mandatory = $true)][long]$WindowHandleValue)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class NoraWindowSmoke
{
    [StructLayout(LayoutKind.Sequential)]
    public struct RECT { public int Left, Top, Right, Bottom; }
    [DllImport("user32.dll", EntryPoint="GetWindowLongW")]
    public static extern int Style(IntPtr window, int index);
    [DllImport("user32.dll")]
    public static extern bool GetWindowRect(IntPtr window, out RECT rect);
    [DllImport("user32.dll")]
    public static extern bool SetWindowPos(IntPtr window, IntPtr after, int x, int y, int w, int h, uint flags);
    [DllImport("user32.dll", EntryPoint="SendMessageW")]
    public static extern IntPtr SendMessage(IntPtr window, uint msg, IntPtr wp, IntPtr lp);
    [DllImport("user32.dll")]
    public static extern bool IsZoomed(IntPtr window);
    [DllImport("user32.dll")]
    public static extern bool IsIconic(IntPtr window);
    [DllImport("user32.dll")]
    public static extern bool PrintWindow(IntPtr window, IntPtr target, uint flags);
}
'@

$handle = [IntPtr]$WindowHandleValue
function Save-EmptyWindow([string]$View) {
    # Capture only the test app's HWND, never the desktop or a user's session.
    if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or $env:GITHUB_ACTIONS -ne 'true' -or
        $env:GITHUB_EVENT_NAME -eq 'workflow_dispatch' -or
        (Test-Path (Join-Path $env:LOCALAPPDATA 'NoraProxy\profiles.dpapi'))) { return }
    Add-Type -AssemblyName System.Drawing
    $dir = Join-Path $env:RUNNER_TEMP 'nora-empty-views'
    [void][IO.Directory]::CreateDirectory($dir)
    $rect = New-Object NoraWindowSmoke+RECT
    if (![NoraWindowSmoke]::GetWindowRect($handle, [ref]$rect)) { throw 'Missing app bounds.' }
    $image = [Drawing.Bitmap]::new(($rect.Right - $rect.Left), ($rect.Bottom - $rect.Top))
    $graphics = [Drawing.Graphics]::FromImage($image)
    try {
        $dc = $graphics.GetHdc()
        try { $rendered = [NoraWindowSmoke]::PrintWindow($handle, $dc, 2) }
        finally { $graphics.ReleaseHdc($dc) }
        if ($rendered) { $image.Save((Join-Path $dir "$View.png"), [Drawing.Imaging.ImageFormat]::Png) }
    } finally { $graphics.Dispose(); $image.Dispose() }
}
function Send-WindowCommand([int]$Command) {
    [void][NoraWindowSmoke]::SendMessage($handle, 0x0112, [IntPtr]$Command, [IntPtr]::Zero)
    Start-Sleep -Milliseconds 250
}
function Find-NoraElement([string]$AutomationId) {
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($handle)
    $condition = [System.Windows.Automation.PropertyCondition]::new(
        [System.Windows.Automation.AutomationElement]::AutomationIdProperty, $AutomationId)
    return $root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $condition)
}
function Assert-LabelsInButtons {
    foreach ($name in 'Home', 'Locations', 'Subscriptions', 'Settings') {
        $button = Find-NoraElement "${name}NavButton"
        $label = Find-NoraElement "${name}NavLabel"
        if ($null -eq $button -or $null -eq $label -or $label.Current.IsOffscreen) {
            throw "Navigation label is not visible: $name"
        }
        $outer = $button.Current.BoundingRectangle
        $inner = $label.Current.BoundingRectangle
        if ($inner.IsEmpty -or $inner.Height -le 0 -or $inner.Width -le 0 -or
            $inner.Left -lt ($outer.Left - 1) -or $inner.Right -gt ($outer.Right + 1) -or
            $inner.Top -lt ($outer.Top - 1) -or $inner.Bottom -gt ($outer.Bottom + 1)) {
            throw "Navigation label is clipped or outside its control: $name"
        }
    }
}

function Invoke-NoraButton([string]$Id) {
    $item = Find-NoraElement $Id
    if (!$item -or !$item.Current.IsEnabled) { throw "Navigation unavailable: $Id" }
    $item.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
    Start-Sleep -Milliseconds 400
}
function Assert-ReportsOptIn {
    Invoke-NoraButton 'SettingsNavButton'
    Save-EmptyWindow '05-settings'
    Invoke-NoraButton 'ReportsNavButton'
    Save-EmptyWindow '06-reports'
    $consent = Find-NoraElement 'ReportConsent'
    $send = Find-NoraElement 'SendReport'
    if (!$consent -or !$send -or $send.Current.IsEnabled) { throw 'Report controls missing or consent bypassed.' }
    $toggle = $consent.GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern)
    if ($toggle.Current.ToggleState -ne [System.Windows.Automation.ToggleState]::Off) { throw 'Reports enabled by default.' }
    foreach ($expected in 'On', 'Off') {
        $toggle.Toggle()
        Start-Sleep -Milliseconds 150
        if ($toggle.Current.ToggleState.ToString() -ne $expected -or $send.Current.IsEnabled) {
            throw 'Unexpected report consent state or an empty report can be sent.'
        }
    }
    Invoke-NoraButton 'HomeNavButton'
    Write-Host 'Report center opens, starts off, toggles, and refuses empty reports.'
}

# Require native caption, sizing frame, and both Windows system buttons.
$nativeFlags = 0x00CF0000
if (([NoraWindowSmoke]::Style($handle, -16) -band $nativeFlags) -ne $nativeFlags) {
    throw 'Native caption, resizing frame, or window buttons are missing.'
}
Start-Sleep -Milliseconds 550
$homePrimary = Find-NoraElement 'ConnectButton'
$homeSummary = Find-NoraElement 'HomeSubscriptionSummary'
$homeNav = Find-NoraElement 'HomeNavButton'
foreach ($action in @($homePrimary, $homeSummary)) {
    if (!$action -or !$homeNav -or $action.Current.IsOffscreen -or
        $action.Current.BoundingRectangle.Bottom -gt $homeNav.Current.BoundingRectangle.Top) {
        throw 'A core Home action is outside the default work-area viewport.'
    }
}
Write-Host 'Connect and subscription actions fit the default desktop viewport.'
Save-EmptyWindow '02-home'
Invoke-NoraButton 'LocationsNavButton'
Save-EmptyWindow '03-locations'
Invoke-NoraButton 'SubscriptionsNavButton'
Save-EmptyWindow '04-subscription'
Assert-ReportsOptIn
Send-WindowCommand 0xF030 # Maximize.
if (![NoraWindowSmoke]::IsZoomed($handle)) { throw 'Maximize failed.' }
Assert-LabelsInButtons
Send-WindowCommand 0xF120 # Restore.
if ([NoraWindowSmoke]::IsZoomed($handle)) { throw 'Restore from maximized failed.' }
Send-WindowCommand 0xF020 # Minimize.
if (![NoraWindowSmoke]::IsIconic($handle)) { throw 'Minimize failed.' }
Send-WindowCommand 0xF120
if ([NoraWindowSmoke]::IsIconic($handle)) { throw 'Restore from minimized failed.' }

$before = New-Object NoraWindowSmoke+RECT
$after = New-Object NoraWindowSmoke+RECT
if (![NoraWindowSmoke]::GetWindowRect($handle, [ref]$before) -or
    ![NoraWindowSmoke]::SetWindowPos($handle, [IntPtr]::Zero, 40, 40, 350, 420, 0x14)) {
    throw 'Could not move and shrink the window.'
}
Start-Sleep -Milliseconds 300
if (![NoraWindowSmoke]::GetWindowRect($handle, [ref]$after) -or
    ($after.Left -eq $before.Left -and $after.Top -eq $before.Top) -or
    ($after.Right - $after.Left) -ge ($before.Right - $before.Left) -or
    ($after.Bottom - $after.Top) -ge ($before.Bottom - $before.Top)) {
    throw 'Window position and size did not change.'
}
Assert-LabelsInButtons
$primary = Find-NoraElement 'ConnectButton'
$nav = Find-NoraElement 'HomeNavButton'
if (!$primary -or $primary.Current.IsOffscreen -or
    $primary.Current.BoundingRectangle.Bottom -gt $nav.Current.BoundingRectangle.Top) {
    throw 'The primary action is clipped on the compact home screen.'
}
Save-EmptyWindow '09-compact-home'
Write-Host 'Maximize, minimize, restore, move, resize, and all four navigation labels verified.'
