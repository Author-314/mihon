param([string]$OutputDirectory = (Join-Path $PSScriptRoot 'build/windows-dependencies'))

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$OutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
New-Item -Path $OutputDirectory -ItemType Directory -Force | Out-Null

function Get-VerifiedArchive {
    param([string]$Url, [string]$Name, [string]$Sha256, [string]$Destination)
    $archive = Join-Path $OutputDirectory $Name
    if (!(Test-Path -LiteralPath $archive -PathType Leaf)) {
        Invoke-WebRequest -Uri $Url -OutFile $archive
    }
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $Sha256) {
        throw "Checksum mismatch for $archive."
    }
    Expand-Archive -LiteralPath $archive -DestinationPath $Destination -Force
}

function Save-Notices {
    param([string]$Root, [hashtable]$Urls)
    $notices = Join-Path $Root 'notices'
    New-Item -Path $notices -ItemType Directory -Force | Out-Null
    foreach ($name in $Urls.Keys) {
        $response = Invoke-WebRequest -Uri $Urls[$name]
        $content = $response.Content
        if ($Urls[$name].EndsWith('?format=TEXT')) {
            $content = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($content))
        }
        Set-Content -LiteralPath (Join-Path $notices $name) -Value $content -Encoding utf8
    }
}

$engineName = 'Suwayomi-Server-v2.4.2373-windows-x64'
$engine = Join-Path $OutputDirectory $engineName
$avif = Join-Path $OutputDirectory 'libavif'
Get-VerifiedArchive "https://github.com/Suwayomi/Suwayomi-Server/releases/download/v2.4.2373/$engineName.zip" "$engineName.zip" 'a8f1c7cf45ca3666afc2e8a06c7f4a968e07cee7d668e8be7cf194273a672a15' $OutputDirectory
Get-VerifiedArchive 'https://github.com/AOMediaCodec/libavif/releases/download/v1.4.2/windows-artifacts.zip' 'libavif-v1.4.2-windows-artifacts.zip' 'cb2d9fea43dcbab1d0707e3b37eb7b08070ad2fb60a2c188c39ec12382c0484a' $avif

Save-Notices -Root $engine -Urls @{
    'Mihon-Apache-2.0.txt' = 'https://raw.githubusercontent.com/Author-314/mihon/main/LICENSE'
    'Suwayomi-MPL-2.0.txt' = 'https://raw.githubusercontent.com/Suwayomi/Suwayomi-Server/v2.4.2373/LICENSE'
}

Save-Notices -Root $avif -Urls @{
    'libavif.txt' = 'https://raw.githubusercontent.com/AOMediaCodec/libavif/v1.4.2/LICENSE'
    'libaom.txt' = 'https://aomedia.googlesource.com/aom/+/refs/tags/v3.14.1/LICENSE?format=TEXT'
    'libaom-patents.txt' = 'https://aomedia.googlesource.com/aom/+/refs/tags/v3.14.1/PATENTS?format=TEXT'
    'dav1d.txt' = 'https://raw.githubusercontent.com/videolan/dav1d/1.5.3/COPYING'
    'libyuv.txt' = 'https://chromium.googlesource.com/libyuv/libyuv/+/644251f25/LICENSE?format=TEXT'
    'libwebp.txt' = 'https://raw.githubusercontent.com/webmproject/libwebp/v1.6.0/COPYING'
    'libjpeg-turbo.txt' = 'https://raw.githubusercontent.com/libjpeg-turbo/libjpeg-turbo/3.1.4.1/LICENSE.md'
    'libjpeg-IJG.txt' = 'https://raw.githubusercontent.com/libjpeg-turbo/libjpeg-turbo/3.1.4.1/README.ijg'
    'libpng.txt' = 'https://raw.githubusercontent.com/pnggroup/libpng/v1.6.58/LICENSE'
    'zlib.txt' = 'https://raw.githubusercontent.com/madler/zlib/v1.3.2/LICENSE'
}

[PSCustomObject]@{ Suwayomi = $engine; LibAvif = $avif }
