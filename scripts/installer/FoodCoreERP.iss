; ==============================================================================
; FoodCore ERP - Instalador 1-Clic Windows (Inno Setup 6)
; Instala app-image + MySQL 8.0 Portable (opcional), crea accesos directos
; y registra/elimina reglas de Windows Defender Firewall (8080, 8443, 9090).
; ==============================================================================

#ifndef MyAppVersion
  #define MyAppVersion "5.9.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\..\target\jpackage-image\FoodCoreERP"
#endif
#ifndef OutputDir
  #define OutputDir "..\..\dist"
#endif

[Setup]
AppId={{8F9D4A1E-4A3F-4E38-A590-18FC20265900}
AppName=FoodCore ERP
AppVersion={#MyAppVersion}
AppPublisher=FoodCore S.A.C.
DefaultDirName={autopf}\FoodCoreERP
DefaultGroupName=FoodCore ERP
DisableProgramGroupPage=yes
OutputDir={#OutputDir}
OutputBaseFilename=FoodCoreERP-{#MyAppVersion}-Setup
Compression=lzma2/normal
SolidCompression=yes
WizardStyle=modern
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible

[Languages]
Name: "spanish"; MessagesFile: "compiler:Languages\Spanish.isl"

[Tasks]
Name: "desktopicon"; Description: "Crear acceso directo en el Escritorio"; GroupDescription: "Accesos directos:"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\FoodCore ERP"; Filename: "{app}\FoodCoreERP.exe"
Name: "{group}\Desinstalar FoodCore ERP"; Filename: "{uninstallexe}"
Name: "{autodesktop}\FoodCore ERP"; Filename: "{app}\FoodCoreERP.exe"; Tasks: desktopicon

[Run]
; Limpiar posibles bloqueos automáticos previos de Windows Firewall en perfil Público
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCoreERP"" profile=public"; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""Java(TM) Platform SE binary"" profile=public"; Flags: runhidden waituntilterminated

; Reglas por puerto TCP (cualquier perfil de red)
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP HTTP (8080)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""FoodCore ERP HTTP (8080)"" dir=in action=allow protocol=TCP localport=8080 profile=any"; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP HTTPS (8443)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""FoodCore ERP HTTPS (8443)"" dir=in action=allow protocol=TCP localport=8443 profile=any"; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP KDS Socket (9090)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""FoodCore ERP KDS Socket (9090)"" dir=in action=allow protocol=TCP localport=9090 profile=any"; Flags: runhidden waituntilterminated

; Reglas explícitas por programa (FoodCoreERP.exe y runtime Java embebido)
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP App (FoodCoreERP.exe)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""FoodCore ERP App (FoodCoreERP.exe)"" dir=in action=allow program=""{app}\FoodCoreERP.exe"" profile=any"; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP Java Runtime (javaw.exe)"""; Flags: runhidden waituntilterminated; Check: ExisteRuntimeJavaw
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""FoodCore ERP Java Runtime (javaw.exe)"" dir=in action=allow program=""{app}\runtime\bin\javaw.exe"" profile=any"; Flags: runhidden waituntilterminated; Check: ExisteRuntimeJavaw
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP Java CLI (java.exe)"""; Flags: runhidden waituntilterminated; Check: ExisteRuntimeJava
Filename: "netsh"; Parameters: "advfirewall firewall add rule name=""FoodCore ERP Java CLI (java.exe)"" dir=in action=allow program=""{app}\runtime\bin\java.exe"" profile=any"; Flags: runhidden waituntilterminated; Check: ExisteRuntimeJava

Filename: "{app}\FoodCoreERP.exe"; Description: "Iniciar FoodCore ERP"; Flags: nowait postinstall skipifsilent

[UninstallRun]
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP HTTP (8080)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP HTTPS (8443)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP KDS Socket (9090)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP App (FoodCoreERP.exe)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP Java Runtime (javaw.exe)"""; Flags: runhidden waituntilterminated
Filename: "netsh"; Parameters: "advfirewall firewall delete rule name=""FoodCore ERP Java CLI (java.exe)"""; Flags: runhidden waituntilterminated

[Code]
function ExisteRuntimeJavaw: Boolean;
begin
  Result := FileExists(ExpandConstant('{app}\runtime\bin\javaw.exe'));
end;

function ExisteRuntimeJava: Boolean;
begin
  Result := FileExists(ExpandConstant('{app}\runtime\bin\java.exe'));
end;
