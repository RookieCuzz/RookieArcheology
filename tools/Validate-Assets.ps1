[CmdletBinding()]
param()

$projectRoot = Split-Path -Parent $PSScriptRoot
$workspaceRoot = Split-Path -Parent $projectRoot
$assetRoot = Join-Path $projectRoot 'craftengine-pack\resourcepack\assets'
$modelRoot = Join-Path $assetRoot 'elitefantasy\models'
$textureRoot = Join-Path $assetRoot 'elitefantasy\textures'
$oraxenRoot = Join-Path $workspaceRoot 'Oraxen Content\Oraxen\pack\assets\elitefantasy'
$itemsAdderRoot = Join-Path $workspaceRoot 'ItemsAdder Content\ItemsAdder\contents\elitefantasy\resourcepack\assets\elitefantasy'
$reportPath = Join-Path $projectRoot 'craftengine-pack\ASSET_VALIDATION.md'

$errors = [System.Collections.Generic.List[string]]::new()
$warnings = [System.Collections.Generic.List[string]]::new()
$modelFiles = Get-ChildItem -LiteralPath $modelRoot -File -Filter '*.json' -Recurse
$textureFiles = Get-ChildItem -LiteralPath $textureRoot -File -Filter '*.png' -Recurse

foreach ($modelFile in $modelFiles) {
    try {
        $model = Get-Content -LiteralPath $modelFile.FullName -Raw | ConvertFrom-Json
    } catch {
        $errors.Add("Invalid JSON: $($modelFile.FullName) - $($_.Exception.Message)")
        continue
    }

    # Preserve the supplied models, but do not hide their original unresolved faces.
    # CE 26.8.1 replaces #missing with an existing texture when validation is enabled.
    $missingFaces = 0
    foreach ($element in $model.elements) {
        foreach ($face in $element.faces.PSObject.Properties) {
            if ($face.Value.texture -eq '#missing') { $missingFaces++ }
        }
    }
    if ($missingFaces -gt 0) {
        $warnings.Add("$($modelFile.Name): $missingFaces original #missing face references; keep CraftEngine resource-pack.validation.enable and fix-missing-texture enabled. Verify the generated model visually; no new texture was fabricated.")
    }

    if ($null -ne $model.parent -and $model.parent -is [string] -and $model.parent.StartsWith('elitefantasy:')) {
        $parentPath = $model.parent.Substring('elitefantasy:'.Length).Replace('/', [System.IO.Path]::DirectorySeparatorChar)
        $parentFile = Join-Path (Join-Path $assetRoot 'elitefantasy\models') ($parentPath + '.json')
        if (-not (Test-Path -LiteralPath $parentFile)) {
            $errors.Add("Missing parent model '$($model.parent)' referenced by $($modelFile.Name)")
        }
    }

    if ($null -eq $model.textures) {
        continue
    }
    foreach ($textureProperty in $model.textures.PSObject.Properties) {
        $reference = [string]$textureProperty.Value
        if ($reference.StartsWith('#') -or -not $reference.StartsWith('elitefantasy:')) {
            continue
        }
        $relativeTexture = $reference.Substring('elitefantasy:'.Length).Replace('/', [System.IO.Path]::DirectorySeparatorChar)
        $textureFile = Join-Path (Join-Path $assetRoot 'elitefantasy\textures') ($relativeTexture + '.png')
        if (-not (Test-Path -LiteralPath $textureFile)) {
            $errors.Add("Missing texture '$reference' referenced by $($modelFile.Name)")
        }
    }
}

$sourceDifferences = [System.Collections.Generic.List[string]]::new()
if ((Test-Path -LiteralPath $oraxenRoot) -and (Test-Path -LiteralPath $itemsAdderRoot)) {
    foreach ($oraxenFile in Get-ChildItem -LiteralPath $oraxenRoot -File -Recurse) {
        $relative = [System.IO.Path]::GetRelativePath($oraxenRoot, $oraxenFile.FullName)
        $itemsAdderFile = Join-Path $itemsAdderRoot $relative
        if (-not (Test-Path -LiteralPath $itemsAdderFile)) {
            $warnings.Add("ItemsAdder copy is missing $relative; Oraxen copy was retained.")
            continue
        }
        $oraxenHash = (Get-FileHash -LiteralPath $oraxenFile.FullName -Algorithm SHA256).Hash
        $itemsAdderHash = (Get-FileHash -LiteralPath $itemsAdderFile -Algorithm SHA256).Hash
        if ($oraxenHash -ne $itemsAdderHash) {
            $sourceDifferences.Add($relative)
        }
    }
}

$aliases = @(
    'dinosaur_fosil_sand_0 -> elitefantasy:custom/items/fish_destroyed_sand_1',
    'fish_destroyed_sand_5 -> elitefantasy:custom/items/fish_destroyed_sand_2',
    'fish_destroyed_sand_6 -> elitefantasy:custom/items/fish_destroyed_sand_1',
    'fossil_shell_sand_0 -> elitefantasy:custom/items/fish_destroyed_sand_1'
)

$report = [System.Text.StringBuilder]::new()
[void]$report.AppendLine('# RookieArcheology asset validation')
[void]$report.AppendLine()
[void]$report.AppendLine("- Models checked: $($modelFiles.Count)")
[void]$report.AppendLine("- Textures checked: $($textureFiles.Count)")
[void]$report.AppendLine("- Errors: $($errors.Count)")
[void]$report.AppendLine("- Warnings: $($warnings.Count)")
[void]$report.AppendLine("- Oraxen/ItemsAdder content differences: $($sourceDifferences.Count)")
[void]$report.AppendLine()
[void]$report.AppendLine('## Intentional model aliases')
[void]$report.AppendLine()
foreach ($alias in $aliases) {
    [void]$report.AppendLine(('- `{0}`' -f $alias))
}
[void]$report.AppendLine()
[void]$report.AppendLine('## Errors')
[void]$report.AppendLine()
if ($errors.Count -eq 0) {
    [void]$report.AppendLine('- None')
} else {
    foreach ($entry in $errors) { [void]$report.AppendLine("- $entry") }
}
[void]$report.AppendLine()
[void]$report.AppendLine('## Warnings')
[void]$report.AppendLine()
if ($warnings.Count -eq 0) {
    [void]$report.AppendLine('- None')
} else {
    foreach ($entry in $warnings) { [void]$report.AppendLine("- $entry") }
}
[void]$report.AppendLine()
[void]$report.AppendLine('## Oraxen / ItemsAdder differing files')
[void]$report.AppendLine()
if ($sourceDifferences.Count -eq 0) {
    [void]$report.AppendLine('- None')
} else {
    foreach ($entry in $sourceDifferences) { [void]$report.AppendLine(('- `{0}`' -f $entry)) }
}

[System.IO.File]::WriteAllText($reportPath, $report.ToString(), [System.Text.UTF8Encoding]::new($false))
Write-Output "Asset validation report: $reportPath"
Write-Output "Models=$($modelFiles.Count) Textures=$($textureFiles.Count) Errors=$($errors.Count) Warnings=$($warnings.Count) Differences=$($sourceDifferences.Count)"
if ($errors.Count -gt 0) {
    exit 1
}
