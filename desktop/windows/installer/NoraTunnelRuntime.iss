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
#ifdef DesktopSource
  #ifdef PreviewBundle
    #define ReviewName "NoraProxy with Xray (Preview)"
    #define ReviewFile "NoraProxy-Xray-Setup-0.2.4-win-x64"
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
AppVersion=0.2.4
AppPublisher=NoraProxy
AppPublisherURL=https://github.com/hazhanhasani/noraproxy
AppVerName={#ReviewName} 0.2.4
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
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Root: String;
  Attr: LongWord;
begin
  Result := '';
  Root := ExpandConstant('{commonpf64}\NoraProxy');
  Attr := GetFileAttributesW(ExpandConstant('{commonpf64}'));
  if (Attr = $FFFFFFFF) or ((Attr and $400) <> 0) then
    Result := 'Program Files was unavailable or redirected.'
  else if CompareText(ExpandConstant('{app}'), Root + '\TunnelRuntime') <> 0 then
    Result := 'Only the protected default installation path is supported.'
  else if GetFileAttributesW(Root) <> $FFFFFFFF then
    Result := 'An existing installation was found. Disconnect, exit NoraProxy and remove the previous runtime or combined installation in Windows Settings first.';
end;
