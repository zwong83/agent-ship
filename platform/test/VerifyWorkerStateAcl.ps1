param([Parameter(Mandatory)][string]$Path)

$ErrorActionPreference = 'Stop'
$acl = Get-Acl -LiteralPath $Path
$sid = [System.Security.Principal.SecurityIdentifier]
$user = [System.Security.Principal.WindowsIdentity]::GetCurrent().User.Value
if ($acl.GetOwner($sid).Value -ne $user) { throw 'Worker state belongs to another user' }

# Owner Rights, Local System and the local Administrators group have well-known SIDs.
$ownerRights = 'S-1-3-4'
$allowed = @($acl.GetAccessRules($true, $true, $sid) |
    Where-Object AccessControlType -eq 'Allow' |
    ForEach-Object { $_.IdentityReference.Value })
if ($user -notin $allowed -and $ownerRights -notin $allowed) { throw 'Missing owner access' }
foreach ($principal in $allowed) {
    if ($principal -notin @($user, $ownerRights, 'S-1-5-18', 'S-1-5-32-544')) {
        throw 'Worker state is shared'
    }
}
