; Separate x64 tunnel component for explicit installation alongside the per-user desktop.
#ifndef RuntimeSource
  #error RuntimeSource is required
#endif
#ifndef BrokerSource
  #error BrokerSource is required
#endif
#ifndef OutputPath
  #error OutputPath is required
#endif
#ifndef NoraCombinedVersion
  #define NoraCombinedVersion "0.2.4"
#endif
#ifndef NoraCombinedPreviousVersion
  #define NoraCombinedPreviousVersion "0.2.4"
#endif
#ifdef NoraCombinedUpgradeGuard
  #if (NoraCombinedPreviousVersion != "0.2.4") && (NoraCombinedPreviousVersion != "0.2.5") && (NoraCombinedPreviousVersion != "0.2.6")
    #error Unknown protected public predecessor
  #endif
  #ifndef DesktopSource
    #error Protected upgrade requires a combined desktop setup
  #endif
  #ifndef PreviewBundle
    #error Protected upgrade is restricted to public Preview lineage
  #endif
  #ifndef NoraCombinedUpgradeGuardSha256
    #error Protected upgrade requires an explicitly pinned guard hash
  #endif
  #if LowerCase(GetSHA256OfFile(NoraCombinedUpgradeGuard)) != LowerCase(NoraCombinedUpgradeGuardSha256)
    #error Embedded protected upgrade guard digest mismatch
  #endif
#endif
#ifdef DesktopSource
  #ifdef PreviewBundle
    #define ReviewName "NoraProxy with Xray (Preview)"
    #define ReviewFile "NoraProxy-Xray-Setup-" + NoraCombinedVersion + "-win-x64"
  #else
    #define ReviewName "NoraProxy with Xray (Review)"
    #define ReviewFile "NoraProxy-Xray-Combined-Review-win-x64"
  #endif
#else
  #ifdef PreviewBundle
    #define ReviewName "NoraProxy Tunnel Runtime (Preview)"
    #define ReviewFile "NoraProxy-TunnelRuntime-Setup-win-x64"
  #else
    #define ReviewName "NoraProxy Tunnel Runtime (Review)"
    #define ReviewFile "NoraProxy-TunnelRuntime-Review-win-x64"
  #endif
#endif
[Setup]
AppId={{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}
AppName={#ReviewName}
AppVersion={#NoraCombinedVersion}
AppPublisher=NoraProxy
AppPublisherURL=https://github.com/hazhanhasani/noraproxy
AppVerName={#ReviewName} {#NoraCombinedVersion}
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=admin
DefaultDirName={commonpf64}\NoraProxy\TunnelRuntime
DisableDirPage=yes
UsePreviousAppDir=no
DisableProgramGroupPage=yes
OutputDir={#OutputPath}
OutputBaseFilename={#ReviewFile}
CloseApplications=no
RestartApplications=no
WizardStyle=modern
SetupIconFile=..\NoraProxy.Windows\Assets\NoraProxy.ico
Compression=lzma2
SolidCompression=yes
UninstallDisplayIcon={app}\NoraProxy.TunnelBroker.exe
[Files]
#ifdef NoraCombinedUpgradeGuard
Source: "{#NoraCombinedUpgradeGuard}"; DestName: "nora-public-combined-upgrade-guard.exe"; Flags: dontcopy noencryption
#endif
Source: "{#BrokerSource}\NoraProxy.TunnelBroker.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\nora-xray-helper.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\wintun.dll"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\notices\*"; DestDir: "{app}\notices"; Flags: ignoreversion
#ifdef DesktopSource
Source: "{#DesktopSource}\*"; DestDir: "{commonpf64}\NoraProxy\Desktop"; Excludes: "*.pdb"; Flags: ignoreversion recursesubdirs createallsubdirs
[Icons]
Name: "{commonprograms}\{#ReviewName}"; Filename: "{commonpf64}\NoraProxy\Desktop\NoraProxy.exe"; WorkingDir: "{commonpf64}\NoraProxy\Desktop"
#endif
[UninstallDelete]
Type: dirifempty; Name: "{commonpf64}\NoraProxy"
[Code]
function GetFileAttributesW(lpFileName: string): LongWord;
  external 'GetFileAttributesW@kernel32.dll stdcall';
#ifdef NoraCombinedUpgradeGuard
function OpenPinnedFile(lpFileName: string; dwDesiredAccess, dwShareMode: LongWord;
  lpSecurityAttributes: LongWord; dwCreationDisposition, dwFlagsAndAttributes,
  hTemplateFile: LongWord): THandle;
  external 'CreateFileW@kernel32.dll stdcall';
function ClosePinnedFile(hObject: THandle): Boolean;
  external 'CloseHandle@kernel32.dll stdcall';
function AllowOwnedUpgrade(const Root: String): Boolean;
var
  Guard: String;
  Pinned: THandle;
  Status: Integer;
begin
  Result := False;
  try
    Guard := ExpandConstant('{tmp}\nora-public-combined-upgrade-guard.exe');
    ExtractTemporaryFile('nora-public-combined-upgrade-guard.exe');
    { Hold an ordinary read-only handle denying writes and deletes through validation and execution. }
    Pinned := OpenPinnedFile(Guard, $80000000, 1, 0, 3, $00200000, 0);
    if Pinned = THandle(-1) then
      exit;
    try
      if (GetFileAttributesW(Guard) and ($400 or $10)) <> 0 then
        exit;
      if CompareText(GetSHA256OfFile(Guard), '{#NoraCombinedUpgradeGuardSha256}') <> 0 then
        exit;
      Status := 1;
      Result := Exec(Guard, '"' + Root + '" "{#NoraCombinedPreviousVersion}" "{#NoraCombinedVersion}" "prepare"',
        ExpandConstant('{sys}'), SW_HIDE, ewWaitUntilTerminated, Status) and (Status = 0);
      Log('Protected public combined ownership check status: ' + IntToStr(Status));
    finally
      ClosePinnedFile(Pinned);
    end;
  except
    Result := False;
  end;
end;
#endif
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Root: String;
  Attr: LongWord;
  ErrorCode: LongInt;
begin
  Result := '';
  Root := ExpandConstant('{commonpf64}\NoraProxy');
  Attr := GetFileAttributesW(ExpandConstant('{commonpf64}'));
  if (Attr = $FFFFFFFF) or ((Attr and $400) <> 0) then
    Result := 'Program Files was unavailable or redirected.'
  else if CompareText(ExpandConstant('{app}'), Root + '\TunnelRuntime') <> 0 then
    Result := 'Only the protected default installation path is supported.'
  else
  begin
    Attr := GetFileAttributesW(Root);
    ErrorCode := DLLGetLastError;
    if Attr <> $FFFFFFFF then
    begin
#ifdef NoraCombinedUpgradeGuard
      if not AllowOwnedUpgrade(Root) then
        Result := 'This installer could not verify an eligible older combined NoraProxy installation. No files have been replaced.';
#else
      Result := 'An existing installation was found. This package cannot verify an in-place upgrade. No files have been replaced.';
#endif
    end
    else if (ErrorCode <> 2) and (ErrorCode <> 3) then
      Result := 'The existing installation path could not be verified. No files have been replaced.';
  end;
end;
