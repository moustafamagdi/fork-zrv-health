# PowerShell 7. Uses the dedicated read-only cf profile. Never exports CSV to disk.
param(
    [ValidateSet('zrv-archive-stage','zrv-archive-302')][string]$Database='zrv-archive-302',
    [ValidatePattern('^[a-f0-9]{64}$')][string]$Id,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$Device,
    [switch]$Recording,
    [switch]$IncludeLocation
)
$ErrorActionPreference='Stop'
$profileName='zrv-trip-read'
$db=(cf d1 list --profile $profileName|ConvertFrom-Json)|Where-Object name -eq $Database
if(!$db.uuid){throw 'Archive unavailable'}
function Read-ArchiveRows([string]$Sql) {
    $response=cf d1 query $db.uuid --profile $profileName --sql $Sql|ConvertFrom-Json
    if($LASTEXITCODE -or !$response.success){throw 'D1 read failed'}
    $response.results
}
if(!$Id) {
    Read-ArchiveRows "SELECT started,samples,duration,average_rpm,max_coolant,max_cvt,max_oil,gps,parts,device,id,complete>=unixepoch()-7776000 AS available FROM drives WHERE complete IS NOT NULL AND complete>=unixepoch()-15552000 ORDER BY started DESC LIMIT 100"
    return
}
if(!$Device){throw 'Select a device and recording from the list'}
$where="device='$Device' AND id='$Id'"
$meta=Read-ArchiveRows "SELECT samples,parts FROM drives WHERE $where AND complete>=unixepoch()-7776000"
if(!$meta.parts){throw 'Missing, incomplete or expired recording'}
$buffer=[IO.MemoryStream]::new()
try {
    for($i=0;$i -lt $meta.parts;$i+=8){
        $chunks=Read-ArchiveRows "SELECT seq,digest,hex(body) AS bytes_hex FROM pieces WHERE $where AND seq>=$i ORDER BY seq LIMIT 8"
        foreach($chunk in $chunks) {
            $bytes=[Convert]::FromHexString($chunk.bytes_hex)
            if([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -ne $chunk.digest){throw 'Chunk mismatch'}
            $buffer.Write($bytes,0,$bytes.Length)
        }
    }
    $buffer.Position=0
    if([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($buffer)) -ne $Id){throw 'Recording mismatch'}
    $buffer.Position=0
    $gzip=[IO.Compression.GzipStream]::new($buffer,[IO.Compression.CompressionMode]::Decompress)
    $reader=[IO.StreamReader]::new($gzip)
    try {
        $header=$reader.ReadLine()
        if ($Recording) {
            $columns=$header.Split(',')
            if (!$header.StartsWith('Time,Seconds,')) { throw 'Only original recordings can be restored' }
            $project=(!$IncludeLocation -and $columns -contains 'Latitude')
            if ($project -and !$header.EndsWith(',Latitude,Longitude,Location accuracy (m)') -and !$header.EndsWith(',Latitude,Longitude,Location accuracy (m),Checkpoint')) { throw 'Unexpected location columns' }
            $keep=0..($columns.Count-1) | Where-Object { $IncludeLocation -or $columns[$_] -notin 'Latitude','Longitude','Location accuracy (m)' }
            $rows=[Collections.Generic.List[string]]::new()
            $rows.Add(($columns[$keep] -join ','))
        }
        $n=0
        while($null -ne ($line=$reader.ReadLine())){
            if(++$n -gt $meta.samples -or $line.Length -gt 8192){throw 'Invalid sample count or width'}
            if ($Recording) {
                $cells=$line.Split(',')
                if ($cells.Count -ne $columns.Count) { throw 'Malformed recording' }
                $rows.Add(($cells[$keep] -join ','))
                continue
            }
            $row=ConvertFrom-Csv -InputObject "$header`n$line"
            if(!$IncludeLocation){foreach($name in 'Latitude','Longitude','Location accuracy (m)'){$row.PSObject.Properties.Remove($name)}}
            $row
        }
        if($n -ne $meta.samples){throw 'Incomplete recording'}
        if ($Recording) { [pscustomobject]@{Rows=$rows} }
    } finally { $reader.Dispose() }
} finally { $buffer.Dispose() }
