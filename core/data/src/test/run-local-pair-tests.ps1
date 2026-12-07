$ErrorActionPreference = 'Stop'
$pairRepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../../../..')).Path

Push-Location $pairRepoRoot
try {
    # Compile offline. Direct JUnitCore avoids a Gradle worker classpath issue on Cyrillic Windows paths.
    & .\gradlew.bat ':core:data:compileDebugJavaWithJavac' ':core:data:compileDebugUnitTestKotlin' '--offline' '-Pandroid.overridePathCheck=true' '-Dcom.android.build.gradle.overridePathCheck=true' '--console=plain' '--max-workers=1'
    if ($LASTEXITCODE -ne 0) { throw 'Local pair test compilation failed' }

    $pairTestClasspath = @(
        'core/data/build/tmp/kotlin-classes/debugUnitTest',
        'core/data/build/tmp/kotlin-classes/debug',
        'core/domain/build/tmp/kotlin-classes/debug'
    )
    $pairGradleHome = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }
    $pairTestArtifacts = @(
        'junit/junit/4.13.2',
        'org.hamcrest/hamcrest-core/1.3',
        'org.jetbrains.kotlin/kotlin-stdlib/2.0.21',
        'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.1',
        'androidx.room/room-common/2.6.1'
    )
    foreach ($pairTestArtifact in $pairTestArtifacts) {
        $pairArtifactPath = Join-Path $pairGradleHome "caches/modules-2/files-2.1/$pairTestArtifact"
        $pairTestClasspath += Get-ChildItem -LiteralPath $pairArtifactPath -Filter '*.jar' -Recurse | Select-Object -ExpandProperty FullName
    }
    & "$env:JAVA_HOME/bin/java.exe" '-cp' ($pairTestClasspath -join [IO.Path]::PathSeparator) 'org.junit.runner.JUnitCore' 'app.vdvoem.core.data.repository.LocalPairContractTest'
    if ($LASTEXITCODE -ne 0) { throw 'Local pair contract tests failed' }

    & python 'core/data/src/test/python/local_pair_sql_test.py'
    if ($LASTEXITCODE -ne 0) { throw 'Local pair SQL tests failed' }
} finally {
    Pop-Location
}
