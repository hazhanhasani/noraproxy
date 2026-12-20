; Per-user desktop upgrade. An unsigned preview may also offer the separate
; protected runtime after interactive consent. Never elevate the desktop.
#define MyAppName "NoraProxy"
#ifndef MyAppVersion
#define MyAppVersion "0.2.4"
#endif
#define MyAppExe "NoraProxy.exe"

[Setup]
AppId={{C1816051-D2AF-4AB6-8BCE-78EAD417DF3D}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName=NoraProxy Windows Preview {#MyAppVersion}
AppPublisher=NoraProxy
AppPublisherURL=https://github.com/hazhanhasani/noraproxy
AppSupportURL=https://github.com/hazhanhasani/noraproxy/issues
DefaultDirName={localappdata}\Programs\NoraProxy
DefaultGroupName=NoraProxy
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
WizardStyle=modern
OutputBaseFilename=NoraProxy-Setup-{#MyAppVersion}-win-x64
Compression=lzma2
SolidCompression=yes
UninstallDisplayIcon={app}\{#MyAppExe}
CloseApplications=yes
RestartApplications=no
UsePreviousAppDir=yes
UsePreviousTasks=no
SetupIconFile=..\NoraProxy.Windows\Assets\NoraProxy.ico
SetupLogging=yes

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Additional shortcuts:"

[Files]
#ifdef RuntimeSetup
Source: "{#RuntimeSetup}"; Flags: dontcopy nocompression
#endif
Source: "..\..\..\out\windows\win-x64\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\NoraProxy"; Filename: "{app}\{#MyAppExe}"; WorkingDir: "{app}"; IconFilename: "{app}\{#MyAppExe}"
Name: "{autodesktop}\NoraProxy"; Filename: "{app}\{#MyAppExe}"; WorkingDir: "{app}"; IconFilename: "{app}\{#MyAppExe}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#MyAppExe}"; Description: "Launch NoraProxy"; Flags: postinstall nowait skipifsilent

#ifdef RuntimeSetup
[Code]
procedure OfferTunnelRuntime;
var
  SetupPath: String;
  LockedFile: TFileStream;
  ExitCode: Integer;
begin
  if WizardSilent then Exit;
  if DirExists(ExpandConstant('{commonpf64}\NoraProxy')) then
  begin
    MsgBox('NoraProxy was updated. The existing protected installation was left unchanged. To replace it, disconnect, exit NoraProxy, remove the old runtime or combined package in Windows Settings and run this installer again.', mbInformation, MB_OK);
    Exit;
  end;
  if MsgBox('Install the Xray and SSH tunnel runtime?' + #13#10#13#10 +
    'This optional system component is required for Xray and SSH. It is unsigned. Windows will ask for administrator permission and may show Unknown publisher.' + #13#10#13#10 +
    'Choose No to keep only the desktop app.', mbConfirmation, MB_YESNO or MB_DEFBUTTON2) <> IDYES then Exit;
  ExtractTemporaryFile('NoraProxy-TunnelRuntime-Setup-win-x64.exe');
  SetupPath := ExpandConstant('{tmp}\NoraProxy-TunnelRuntime-Setup-win-x64.exe');
  { Open read-only, deny writes and replacement during verification and launch. }
  LockedFile := TFileStream.Create(SetupPath, $0020);
  try
    if CompareText(GetSHA256OfFile(SetupPath), '{#RuntimeDigest}') <> 0 then
      RaiseException('The embedded tunnel installer failed verification.');
    if not ShellExec('open', SetupPath, '', ExpandConstant('{tmp}'), SW_SHOWNORMAL, ewWaitUntilTerminated, ExitCode)
       or (ExitCode <> 0) then
      MsgBox('The desktop was updated. Tunnel setup did not complete. Run this installer again to retry.', mbInformation, MB_OK);
  finally
    LockedFile.Free;
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if CurStep = ssPostInstall then
    try
      OfferTunnelRuntime;
    except
      MsgBox('The desktop was updated but tunnel setup could not be verified or started.', mbError, MB_OK);
    end;
end;
#endif
