; CI-only fresh-install prototype. Do not distribute.
#ifndef RuntimeSource
  #error RuntimeSource is required
#endif
#ifndef BrokerSource
  #error BrokerSource is required
#endif
#ifndef OutputPath
  #error OutputPath is required
#endif
[Setup]
AppId=NoraProxy.Runtime.CiOnly
AppName=Nora Proxy Tunnel Runtime (CI only)
AppVersion=0.0.1
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=admin
DefaultDirName={commonpf64}\NoraProxy\TunnelRuntime
DisableDirPage=yes
UsePreviousAppDir=no
DisableProgramGroupPage=yes
OutputDir={#OutputPath}
OutputBaseFilename=NoraRuntimeCiSetup
CloseApplications=no
RestartApplications=no
SetupLogging=yes

[Files]
Source: "{#BrokerSource}\NoraProxy.TunnelBroker.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\nora-xray-helper.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "{#RuntimeSource}\wintun.dll"; DestDir: "{app}"; Flags: ignoreversion

[Code]
function GetFileAttributesW(lpFileName: string): LongWord;
  external 'GetFileAttributesW@kernel32.dll stdcall';

function InitializeSetup(): Boolean;
begin
  Result := (CompareText(GetEnv('GITHUB_ACTIONS'), 'true') = 0) and
            (CompareText(GetEnv('RUNNER_ENVIRONMENT'), 'github-hosted') = 0);
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Root, Target: String;
  Attr: LongWord;
begin
  Result := '';
  Root := ExpandConstant('{commonpf64}\NoraProxy');
  Target := ExpandConstant('{app}');
  Attr := GetFileAttributesW(ExpandConstant('{commonpf64}'));
  if (Attr = $FFFFFFFF) or ((Attr and $400) <> 0) then
    Result := 'Program Files was unavailable or redirected.'
  else if CompareText(Target, Root + '\TunnelRuntime') <> 0 then
    Result := 'Custom install paths are not supported.'
  else if GetFileAttributesW(Root) <> $FFFFFFFF then
    Result := 'Only a fresh, unused Nora Proxy path is supported.';
end;
