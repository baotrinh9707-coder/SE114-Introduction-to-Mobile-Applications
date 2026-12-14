$ErrorActionPreference = 'Stop'
$compose = Join-Path $PSScriptRoot 'compose.yaml'
$seed = Join-Path $PSScriptRoot '../../src/test/resources/db/demo/seed_demo.sql'
$health = Invoke-RestMethod 'http://127.0.0.1:18081/actuator/health' -TimeoutSec 10
if ($health.status -ne 'UP') { throw 'The Android demo backend is not ready.' }

$photos = @{
    bicycle = 'https://upload.wikimedia.org/wikipedia/commons/0/08/Zullo_road_race_bike.jpg'
    coffee = 'https://upload.wikimedia.org/wikipedia/commons/3/39/De_Longhi_coffee_machine.jpg'
    chair = 'https://upload.wikimedia.org/wikipedia/commons/d/d8/Mirra_Chair_by_Studio_7.5_-_Herman_Miller.jpg'
    plant = 'https://upload.wikimedia.org/wikipedia/commons/5/59/Monstera_V.jpg'
}

foreach ($photo in $photos.GetEnumerator()) {
    $tempPhoto = New-TemporaryFile
    try {
        Invoke-WebRequest -Uri $photo.Value -OutFile $tempPhoto.FullName -TimeoutSec 60
        curl.exe --fail-with-body --silent --show-error --aws-sigv4 'aws:amz:us-east-1:s3' `
            --user 'nearby:nearby-secret' --header 'Content-Type: image/jpeg' `
            --upload-file $tempPhoto.FullName "http://127.0.0.1:19001/nearby-images/demo/android/$($photo.Key).jpg"
        if ($LASTEXITCODE -ne 0) { throw "Could not upload demo photo $($photo.Key)." }
    }
    finally {
        Remove-Item -LiteralPath $tempPhoto.FullName
    }
}

[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
Get-Content -LiteralPath $seed,(Join-Path $PSScriptRoot 'listings.sql') -Raw |
    docker compose -f $compose exec -T postgres psql -v ON_ERROR_STOP=1 --single-transaction -U nearby -d nearby -f -
if ($LASTEXITCODE -ne 0) { throw 'The Android demo fixture could not be loaded.' }
