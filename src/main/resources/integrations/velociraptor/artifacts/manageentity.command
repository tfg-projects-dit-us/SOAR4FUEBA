SELECT * FROM Artifact.UEBA.SOAR.ManageEntity(
  Action="ADD",
  Evidence="userlogon",
  Username="usuario_sospechoso",
  VigilanceLevel="CRITICAL"
)