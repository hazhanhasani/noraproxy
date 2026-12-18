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
#ifndef NoraReviewVersion
  #define NoraReviewVersion "0.2.2"
#endif
#ifdef NoraReviewUpgradeGuard
  #ifndef DesktopSource
    #error Owned in-place upgrades require the combined desktop package
  #endif
  #ifndef NoraReviewUpgradeGuardSha256
    #error Owned in-place upgrade guard digest is required
  #endif
  #ifndef PreviousReviewVersion
    #error Pin a previous review version explicitly
  #endif
  #define NoraReviewCandidateAppHash GetSHA256OfFile(DesktopSource + "\NoraProxy.exe")
  #define NoraReviewCandidateBrokerHash GetSHA256OfFile(BrokerSource + "\NoraProxy.TunnelBroker.exe")
#endif
#ifdef DesktopSource
  #define ReviewName "NoraProxy with Xray (Review)"
  #define ReviewFile "NoraProxy-Xray-Combined-Review-win-x64"
#else
  #define ReviewName "NoraProxy Tunnel Runtime (Review)"
  #define ReviewFile "NoraProxy-TunnelRuntime-Review-win-x64"
#endif
[Setup]
AppId={{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}
AppName={#ReviewName}
AppVersion={#NoraReviewVersion}
AppPublisher=NoraProxy
AppPublisherURL=https://github.com/hazhanhasani/noraproxy
AppVerName={#ReviewName} {#NoraReviewVersion}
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
#ifdef NoraReviewUpgradeGuard
Source: "{#NoraReviewUpgradeGuard}"; DestName: "nora-review-upgrade-guard.exe"; Flags: dontcopy noencryption
#endif
Source: "{#BrokerSource}\NoraProxy.TunnelBroker.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\nora-xray-helper.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\wintun.dll"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\notices\*"; DestDir: "{app}\notices"; Flags: ignoreversion
#ifdef DesktopSource
Source: "{#DesktopSource}\*"; DestDir: "{commonpf64}\NoraProxy\Desktop"; Excludes: "*.pdb"; Flags: ignoreversion recursesubdirs createallsubdirs
[Icons]
Name: "{commonprograms}\NoraProxy with Xray (Review)"; Filename: "{commonpf64}\NoraProxy\Desktop\NoraProxy.exe"; WorkingDir: "{commonpf64}\NoraProxy\Desktop"
#endif
[UninstallDelete]
Type: dirifempty; Name: "{commonpf64}\NoraProxy"
[Code]
#ifdef NoraReviewUpgradeGuard
type
  TReviewDirIdentity = record
    Attributes: LongWord;
    CreatedLow: LongWord;
    CreatedHigh: LongWord;
    AccessLow: LongWord;
    AccessHigh: LongWord;
    WriteLow: LongWord;
    WriteHigh: LongWord;
    VolumeSerial: LongWord;
    SizeHigh: LongWord;
    SizeLow: LongWord;
    LinkCount: LongWord;
    IndexHigh: LongWord;
    IndexLow: LongWord;
  end;

const
  ReviewRegistryKey = 'SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}_is1';

var
  ReviewRootVerified: Boolean;
  ReviewRootIdentity: TReviewDirIdentity;

#endif
function GetFileAttributesW(lpFileName: string): LongWord;
  external 'GetFileAttributesW@kernel32.dll stdcall';
#ifdef NoraReviewUpgradeGuard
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
    Guard := ExpandConstant('{tmp}\nora-review-upgrade-guard.exe');
    ExtractTemporaryFile('nora-review-upgrade-guard.exe');
    { Hold an ordinary read-only handle denying writes and deletes through validation and execution. }
    Pinned := OpenPinnedFile(Guard, $80000000, 1, 0, 3, $00200000, 0);
    if Pinned = THandle(-1) then
      exit;
    try
      if (GetFileAttributesW(Guard) and ($400 or $10)) <> 0 then
        exit;
      if CompareText(GetSHA256OfFile(Guard), '{#NoraReviewUpgradeGuardSha256}') <> 0 then
        exit;
      Status := 1;
      Result := Exec(Guard, '"' + Root + '" "{#PreviousReviewVersion}" "{#NoraReviewVersion}" "prepare"',
        ExpandConstant('{sys}'), SW_HIDE, ewWaitUntilTerminated, Status) and (Status = 0);
      Log('Protected Review ownership check status: ' + IntToStr(Status));
    finally
      ClosePinnedFile(Pinned);
    end;
  except
    Result := False;
  end;
end;
#endif

#ifdef NoraReviewUpgradeGuard
function GetReviewDirInfo(DirectoryHandle: THandle; var Info: TReviewDirIdentity): Boolean;
  external 'GetFileInformationByHandle@kernel32.dll stdcall';
function SetReviewDirDisposition(DirectoryHandle: THandle; InfoClass: Integer; var DeleteFlag: Byte;
  DataSize: LongWord): Boolean;
  external 'SetFileInformationByHandle@kernel32.dll stdcall';

function ExpectedReviewRoot(var Root: String): Boolean;
var
  ProgramFilesDir: String;
  Attr: LongWord;
begin
  ProgramFilesDir := ExpandConstant('{commonpf64}');
  Root := ProgramFilesDir + '\NoraProxy';
  Attr := GetFileAttributesW(ProgramFilesDir);
  Result := IsAdminInstallMode and Is64BitInstallMode and
    (Attr <> $FFFFFFFF) and ((Attr and $410) = $10) and
    (CompareText(ExpandConstant('{app}'), Root + '\TunnelRuntime') = 0);
end;

function MatchesRegularReviewFile(const Path, Expected: String): Boolean;
var
  Attr: LongWord;
begin
  Attr := GetFileAttributesW(Path);
  Result := (Attr <> $FFFFFFFF) and ((Attr and $410) = 0);
  if Result then
    Result := CompareText(GetSHA256OfFile(Path), Expected) = 0;
end;

function GetRegularReviewDirIdentity(Handle: THandle; var Identity: TReviewDirIdentity): Boolean;
begin
  Result := False;
  if GetReviewDirInfo(Handle, Identity) then
    Result := ((Identity.Attributes and $410) = $10) and
      ((Identity.IndexHigh <> 0) or (Identity.IndexLow <> 0));
end;

procedure RememberOwnedReviewRoot;
var
  Root, RegisteredVersion: String;
  Handle: THandle;
begin
  ReviewRootVerified := False;
  try
    if not ExpectedReviewRoot(Root) then
      exit;
    if not RegQueryStringValue(HKLM64, ReviewRegistryKey, 'DisplayVersion', RegisteredVersion) then
      exit;
    if RegisteredVersion <> '{#NoraReviewVersion}' then
      exit;
    { Open the exact directory itself, never follow a reparse point. }
    Handle := OpenPinnedFile(Root, $80, $7, 0, 3, $02200000, 0);
    if Handle = THandle(-1) then
      exit;
    try
      ReviewRootVerified := GetRegularReviewDirIdentity(Handle, ReviewRootIdentity) and
        MatchesRegularReviewFile(Root + '\Desktop\NoraProxy.exe', '{#NoraReviewCandidateAppHash}') and
        MatchesRegularReviewFile(Root + '\TunnelRuntime\NoraProxy.TunnelBroker.exe', '{#NoraReviewCandidateBrokerHash}');
      if ReviewRootVerified then
        Log('Remembered the exact Review directory backed by this installer desktop and broker.');
    finally
      ClosePinnedFile(Handle);
    end;
  except
    ReviewRootVerified := False;
  end;
end;

procedure RemoveEmptyOwnedReviewRoot;
var
  Root: String;
  Handle: THandle;
  Current: TReviewDirIdentity;
  DeleteThisDirectory: Byte;
begin
  if not ReviewRootVerified then
    exit;
  try
    if not ExpectedReviewRoot(Root) then
      exit;
    if RegKeyExists(HKLM64, ReviewRegistryKey) then
      exit;
    { DELETE | FILE_READ_ATTRIBUTES on this same directory, not its children. }
    Handle := OpenPinnedFile(Root, $10080, $7, 0, 3, $02200000, 0);
    if Handle = THandle(-1) then
      exit;
    try
      if not GetRegularReviewDirIdentity(Handle, Current) then
        exit;
      if (Current.VolumeSerial <> ReviewRootIdentity.VolumeSerial) or
        (Current.IndexHigh <> ReviewRootIdentity.IndexHigh) or (Current.IndexLow <> ReviewRootIdentity.IndexLow) or
        (Current.CreatedHigh <> ReviewRootIdentity.CreatedHigh) or (Current.CreatedLow <> ReviewRootIdentity.CreatedLow) then
        exit;
      { FileDispositionInfo (4) can delete only this directory, and only if empty.
        The OS does the emptiness check atomically on this already verified handle. }
      DeleteThisDirectory := 1;
      if SetReviewDirDisposition(Handle, 4, DeleteThisDirectory, 1) then
        Log('Post-uninstall removed the same empty, installer-owned Review parent.')
      else
        Log('Post-uninstall left the Review parent unchanged because it was not eligible for empty-directory removal.');
    finally
      ClosePinnedFile(Handle);
    end;
  except
    Log('Post-uninstall left the Review parent untouched.');
  end;
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usUninstall then
    RememberOwnedReviewRoot;
  if CurUninstallStep = usPostUninstall then
    RemoveEmptyOwnedReviewRoot;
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
#ifdef NoraReviewUpgradeGuard
      if not AllowOwnedUpgrade(Root) then
        Result := 'This installer could not verify an eligible older combined NoraProxy Review installation. No files have been replaced.';
#else
      Result := 'An existing installation was found. Disconnect and remove the previous runtime in Windows Settings before installing this review build.';
#endif
    end
    else if (ErrorCode <> 2) and (ErrorCode <> 3) then
      Result := 'The existing installation path could not be verified. No files have been replaced.';
  end;
end;
