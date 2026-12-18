# Read-only MSI inspection. This helper does not verify trust by itself.
function Assert-NoraWindowsStableMsiMetadata {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$PackagePath,
        [Parameter(Mandatory)][string]$ExpectedVersion,
        [Parameter(Mandatory)][string]$ExpectedUpgradeCode
    )
    if (!$IsWindows) { throw 'Windows Installer metadata inspection requires Windows.' }
    if (-not ('NoraStableAcceptanceMsi' -as [type])) {
# Open the verified MSI database read-only; never invoke msiexec or load any custom action.
Add-Type -TypeDefinition @'
using System;
using System.Text;
using System.Runtime.InteropServices;

public static class NoraStableAcceptanceMsi
{
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiOpenDatabaseW(string path, IntPtr mode, out uint handle);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiDatabaseOpenViewW(uint handle, string sql, out uint view);
    [DllImport("msi.dll", ExactSpelling=true)] static extern uint MsiViewExecute(uint view, uint record);
    [DllImport("msi.dll", ExactSpelling=true)] static extern uint MsiViewFetch(uint view, out uint record);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiRecordGetStringW(uint record, uint field, StringBuilder value, ref uint size);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiGetSummaryInformationW(uint handle, string path, uint updateCount, out uint summary);
    [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
    static extern uint MsiSummaryInfoGetPropertyW(uint summary, uint property, out uint type, out int integerValue,
        out System.Runtime.InteropServices.ComTypes.FILETIME fileTime, StringBuilder value, ref uint size);
    [DllImport("msi.dll", ExactSpelling=true)] static extern uint MsiCloseHandle(uint handle);

    static void Verify(uint status) {
        if (status != 0) throw new InvalidOperationException("MSI read-only query failed: " + status);
    }
    public static string Read(string path, string sql) {
        uint db=0, view=0, record=0;
        try {
            Verify(MsiOpenDatabaseW(path,IntPtr.Zero,out db));
            Verify(MsiDatabaseOpenViewW(db,sql,out view));
            Verify(MsiViewExecute(view,0));
            uint result=MsiViewFetch(view,out record);
            if(result==259) return null;  // no matching row
            Verify(result);
            var value = new StringBuilder(2048);
            uint limit=2048;
            Verify(MsiRecordGetStringW(record,1,value,ref limit));
            return value.ToString();
        } finally {
            if(record!=0) MsiCloseHandle(record);
            if(view!=0) MsiCloseHandle(view);
            if(db!=0) MsiCloseHandle(db);
        }
    }
    public static string Template(string path) {
        uint info=0;
        try {
            Verify(MsiGetSummaryInformationW(0,path,0,out info));
            var value=new StringBuilder(2048);
            uint limit=2048;
            Verify(MsiSummaryInfoGetPropertyW(info,7,out _,out _,out _,value,ref limit));
            return value.ToString();
        } finally { if(info!=0) MsiCloseHandle(info); }
    }
}
'@
    }
    function Read-Cell([string]$Statement) { return [NoraStableAcceptanceMsi]::Read($PackagePath, $Statement) }
    $product = Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''ProductVersion'''
    $upgrade = Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''UpgradeCode'''
    $allUsers = Read-Cell 'SELECT `Value` FROM `Property` WHERE `Property`=''ALLUSERS'''
    $installBlock = Read-Cell 'SELECT `Condition` FROM `LaunchCondition` WHERE `Condition`=''0'''
    if ($product -cne $ExpectedVersion -or $null -eq $upgrade -or
        $upgrade.Trim('{}') -ine $ExpectedUpgradeCode -or $allUsers -cne '1' -or
        [NoraStableAcceptanceMsi]::Template($PackagePath) -cnotmatch '\Ax64;' -or $null -ne $installBlock) {
        throw 'MSI identity, x64 per-machine scope or dry-run-block condition is not valid for publication.'
    }
    $begin = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''InstallInitialize''')
    $remove = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''RemoveExistingProducts''')
    $end = [int](Read-Cell 'SELECT `Sequence` FROM `InstallExecuteSequence` WHERE `Action`=''InstallFinalize''')
    $downgrade = Read-Cell 'SELECT `Condition` FROM `LaunchCondition` WHERE `Condition`=''NOT WIX_DOWNGRADE_DETECTED'''
    if ($begin -le 0 -or $begin -ge $remove -or $remove -ge $end -or $null -eq $downgrade) {
        throw 'Missing MSI downgrade refusal or transactional major-upgrade sequencing.'
    }
}
