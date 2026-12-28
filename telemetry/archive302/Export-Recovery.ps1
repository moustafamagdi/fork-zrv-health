# PowerShell 7. Owner-only export using the local read-only cf profile. No public download endpoint.
param([Parameter(Mandatory)][string]$Destination,[switch]$IncludeLocation,
      [ValidateRange(1,100)][int]$Limit=25,[switch]$IncludeCheckpoints)
$ErrorActionPreference='Stop'
$read=Join-Path $PSScriptRoot 'Read-Archive.ps1'
$list=& $read | Where-Object available | Select-Object -First $Limit
$files=@{}
$names=@{}
$segments=@{}
$total=0
foreach($item in $list) {
    $rows=(& $read -Device $item.device -Id $item.id -Recording -IncludeLocation:$IncludeLocation).Rows
    $total+=($rows -join "`n").Length
    if($total -gt 100MB){throw 'Reduce Limit to fit one recovery file'}
    if ($rows[0].EndsWith(',Checkpoint')) {
        if (!$IncludeCheckpoints) { continue }
        $stamp=$rows[1].Split(',')[-1]
        if ($stamp -notmatch '^\d{13}$') {throw 'Bad checkpoint'}
        $key=$item.device+$stamp
        if (!$segments.ContainsKey($key)) { $segments[$key]=[Collections.Generic.List[string]]::new(); $segments[$key].Add($rows[0].Replace(',Checkpoint','')) }
        if ($segments[$key][0] -ne $rows[0].Replace(',Checkpoint','')) {throw 'Mixed checkpoint scopes'}
        for($i=1;$i -lt $rows.Count;$i++){
            if (!$rows[$i].EndsWith(",$stamp")) {throw 'Mixed checkpoints'}
            $segments[$key].Add($rows[$i].Substring(0,$rows[$i].LastIndexOf(',')))
        }
        continue
    }
    $files[$item.id]=$rows
}
foreach($entry in $segments.GetEnumerator()) {
    $rows=$entry.Value
    $ordered=@($rows[1..($rows.Count-1)]|Sort-Object { [double]$_.Split(',')[1] })
    $first=$ordered[0].Split(',')[0]
    $last=$ordered[-1].Split(',')[0]
    # Prefer a finalized recording when it already contains both endpoints.
    $covered=$false
    foreach($full in $files.Values) {
        if ($full[1].Split(',')[0] -eq $first -and $full[-1].Split(',')[0] -ge $last) { $covered=$true; break }
    }
    if(!$covered){ $files[$entry.Key]=@($rows[0])+$ordered }
}
if (!$files.Count) {throw 'No recordings in selection'}
$out=[IO.File]::Open($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination),[IO.FileMode]::CreateNew)
try {
    $zip=[IO.Compression.ZipArchive]::new($out,[IO.Compression.ZipArchiveMode]::Create)
    function Write-RecoveryEntry($Name,$Lines){
        $writer=[IO.StreamWriter]::new($zip.CreateEntry($Name).Open(),[Text.UTF8Encoding]::new($false))
        try { $writer.NewLine="`n";foreach($line in $Lines){$writer.WriteLine($line)} } finally {$writer.Dispose()}
    }
    Write-RecoveryEntry 'backup.txt' @('OBD2 Reader backup','format=1','app=Cloudflare 304',"made=$([DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds())","routes=$($IncludeLocation.IsPresent.ToString().ToLowerInvariant())",'vin=false','settings=0',"drives=$($files.Count)")
    Write-RecoveryEntry 'settings.txt' @()
    foreach($rows in $files.Values) {
        $stamp=$rows[1].Substring(0,19).Replace(':','').Replace(' ','_')
        if ($stamp -notmatch '^20\d\d-\d\d-\d\d_\d{6}$'){throw 'Bad time'}
        $names[$stamp]=1+[int]$names[$stamp]
        $suffix=if ($names[$stamp] -gt 1) {"_"+$names[$stamp]} else {''}
        Write-RecoveryEntry "drives/OBD2Reader_$stamp$suffix.csv" $rows
    }
} finally {if($zip){$zip.Dispose()};$out.Dispose()}
Write-Output "Recovery recordings $($files.Count)"
