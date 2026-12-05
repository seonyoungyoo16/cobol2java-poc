window.SEED = {
 "review": {
  "model": "claude-opus-5-5",
  "modelLabel": "Claude Opus 5.5",
  "createdAt": "2026-12-05T12:45:10.790352200Z",
  "seconds": 100.0,
  "inputTokens": 38398,
  "outputTokens": 10383,
  "text": "## 요약\n- CBTRN01C는 일일 거래 파일(DALYTRAN)을 순차로 읽습니다. 레코드마다 카드번호로 XREF를 조회하고, 찾으면 계좌(ACCOUNT)를 조회한 뒤 결과를 DISPLAY합니다. 출력 파일은 쓰지 않습니다.\n- 변환본은 문장 단위로 원본을 충실히 따릅니다. 원본의 버그도 그대로 옮겼습니다(EOF 뒤 마지막 레코드 재조회, COBOL 373행의 CUSTFILE-STATUS 오용).\n- 주의할 점: 결과물이 stdout과 종료 코드뿐이므로 \"출력 파일 바이트 비교\"만으로는 이 프로그램이 항상 통과합니다. 비교 대상에 stdout(가능하면 stderr)과 종료 코드를 반드시 넣어야 합니다.\n\n## 동작이 달라질 수 있는 지점\n\n- **1. 비정상 종료 경로 (`CEE3ABD` 호출)**\n  - 원본 COBOL 469~473행, Java 809행.\n  - GnuCOBOL에는 `CEE3ABD`가 없습니다. 스텁이 없으면 \"module not found\" 런타임 오류로 즉시 종료하고, 종료 코드와 stderr 메시지가 남습니다.\n  - Java `Cob.call`이 모듈 미존재 시 예외로 종료하는지, 그냥 반환하는지는 확인 필요입니다.\n  - 그냥 반환하면 오픈 실패 뒤에도 다음 OPEN을 계속 실행합니다(Java 260~270행). 읽기 오류 뒤에는 Java 272~306행 루프가 끝나지 않고 오류 메시지를 반복 출력합니다.\n  - 드러나는 입력: TRANFILE 등 아무 파일이나 없게 해서 상태 `35`를 만들거나, DALYTRAN 마지막 레코드를 짧게 만듭니다.\n\n- **2. `goback()` 이후의 fall-through 호출**\n  - 원본 COBOL 197행, Java 233~253행과 322행.\n  - Java 235행 `mainPara()`가 끝난 뒤 236~252행에서 모든 문단을 다시 순서대로 호출합니다.\n  - `goback()`이 예외 등으로 실행을 확실히 끊지 않으면 닫힌 파일 READ, 재 OPEN, ABEND 메시지가 추가로 출력됩니다. `goback()`의 구현은 확인 필요입니다.\n  - 드러나는 입력: 정상 입력 아무것이나. 정상 종료 시 마지막 줄이 `END OF EXECUTION OF PROGRAM CBTRN01C`인지, 종료 코드가 0인지 봅니다."
 },
 "sendFiles": [
  {
   "name": "CBTRN01C.cbl",
   "bytes": 18461
  },
  {
   "name": "CVTRA06Y.cpy",
   "bytes": 1559
  },
  {
   "name": "CVCUS01Y.cpy",
   "bytes": 1614
  },
  {
   "name": "CVACT03Y.cpy",
   "bytes": 747
  },
  {
   "name": "CVACT02Y.cpy",
   "bytes": 744
  },
  {
   "name": "CVACT01Y.cpy",
   "bytes": 1145
  },
  {
   "name": "CVTRA05Y.cpy",
   "bytes": 1567
  },
  {
   "name": "Cbtrn01c.java",
   "bytes": 42683
  }
 ],
 "project": "CardDemo 배치",
 "totals": {
  "programs": 12,
  "lines": 4546,
  "statements": 2421,
  "convertible": 5,
  "verified": 5,
  "runs": 12
 },
 "programs": [
  {
   "id": "CBACT01C",
   "file": "CBACT01C.cbl",
   "lines": 358,
   "statements": 190,
   "blockers": 6,
   "status": "blocked",
   "javaClass": null,
   "cobolSha": "9f713bdadbe8f0e72d9f07e9f3f8e17e700014f2ef371a7d85375515b0ced861",
   "javaSha": null,
   "javaLines": 0,
   "copybooks": [
    "CVACT01Y",
    "CODATECN"
   ]
  },
  {
   "id": "CBACT02C",
   "file": "CBACT02C.cbl",
   "lines": 129,
   "statements": 63,
   "blockers": 0,
   "status": "verified",
   "javaClass": "carddemo.batch.Cbact02c",
   "cobolSha": "8bcf0b6062dd58fb8bcc3121847e932adc021ac11571255f1d8f3cdbe05fd152",
   "javaSha": "887da66089181f617b7f85dd1a48d43bb7af0291bfb5e43020a78154e8988982",
   "javaLines": 267,
   "copybooks": [
    "CVACT02Y"
   ]
  },
  {
   "id": "CBACT03C",
   "file": "CBACT03C.cbl",
   "lines": 130,
   "statements": 64,
   "blockers": 0,
   "status": "verified",
   "javaClass": "carddemo.batch.Cbact03c",
   "cobolSha": "2616003ab8684396612dadb3dc21032b00356733147af9fb253e26eb90ceb30d",
   "javaSha": "6165bcf15e5c58cda4b03de409a617d3757c25ca3ab5ddbfccbc4ecedc819c44",
   "javaLines": 266,
   "copybooks": [
    "CVACT03Y"
   ]
  },
  {
   "id": "CBACT04C",
   "file": "CBACT04C.cbl",
   "lines": 552,
   "statements": 294,
   "blockers": 0,
   "status": "verified",
   "javaClass": "carddemo.batch.Cbact04c",
   "cobolSha": "7e836a3027029d3b25c132133612fca0b4b26b3debdb73b39e19e1e87b20bafc",
   "javaSha": "ea87be6e45226049ceada21f27a3d5d1c9c1e4e8dd173e8e84fe79d5f1e53713",
   "javaLines": 1042,
   "copybooks": [
    "CVTRA01Y",
    "CVACT03Y",
    "CVTRA02Y",
    "CVACT01Y",
    "CVTRA05Y"
   ]
  },
  {
   "id": "CBCUS01C",
   "file": "CBCUS01C.cbl",
   "lines": 130,
   "statements": 64,
   "blockers": 0,
   "status": "verified",
   "javaClass": "carddemo.batch.Cbcus01c",
   "cobolSha": "a7a64de0eda9e85e0ea27f3e083e0b26d6d5ca9ac03f51bbcd66dc40ce7a8054",
   "javaSha": "6f891d9c533873e0c572cfc8b4bd77007bb8cd95e475b8d812501be63e04041c",
   "javaLines": 282,
   "copybooks": [
    "CVCUS01Y"
   ]
  },
  {
   "id": "CBEXPORT",
   "file": "CBEXPORT.cbl",
   "lines": 396,
   "statements": 224,
   "blockers": 8,
   "status": "blocked",
   "javaClass": null,
   "cobolSha": "78dc9ac2c6861ad66b64ec8d74f544255c5237d9661fc47f8bae02746c8cba63",
   "javaSha": null,
   "javaLines": 0,
   "copybooks": [
    "CVCUS01Y",
    "CVACT01Y",
    "CVACT03Y",
    "CVTRA05Y",
    "CVACT02Y",
    "CVEXPORT"
   ]
  },
  {
   "id": "CBIMPORT",
   "file": "CBIMPORT.cbl",
   "lines": 337,
   "statements": 175,
   "blockers": 18,
   "status": "blocked",
   "javaClass": null,
   "cobolSha": "d6ebfd41d7c6dceb21d8def0c153ba5f7302e1d66a067e9a48fd46e4fcc15c07",
   "javaSha": null,
   "javaLines": 0,
   "copybooks": [
    "CVCUS01Y",
    "CVACT01Y",
    "CVACT03Y",
    "CVTRA05Y",
    "CVACT02Y",
    "CVEXPORT"
   ]
  },
  {
   "id": "CBSTM03A",
   "file": "CBSTM03A.CBL",
   "lines": 773,
   "statements": 424,
   "blockers": 60,
   "status": "blocked",
   "javaClass": null,
   "cobolSha": "4b624c6b2ab9797fdfccc20960aeecb9b582cfaa746f6eced52861d9ef4e1ba3",
   "javaSha": null,
   "javaLines": 0,
   "copybooks": [
    "COSTM01",
    "CVACT03Y",
    "CUSTREC",
    "CVACT01Y"
   ]
  },
  {
   "id": "CBSTM03B",
   "file": "CBSTM03B.CBL",
   "lines": 162,
   "statements": 53,
   "blockers": 15,
   "status": "blocked",
   "javaClass": null,
   "cobolSha": "3c7cb2e750de8179d6cf9de4ac473972666f2c71c2d4cc8b5be42d0c9f235987",
   "javaSha": null,
   "javaLines": 0,
   "copybooks": []
  },
  {
   "id": "CBTRN01C",
   "file": "CBTRN01C.cbl",
   "lines": 415,
   "statements": 216,
   "blockers": 0,
   "status": "verified",
   "javaClass": "carddemo.batch.Cbtrn01c",
   "cobolSha": "be6a1317d09e3bc751882b51ed81ad71d652a308753b761014314f065e8fe011",
   "javaSha": "8a1f275d072bda77d92a99868337a9a441318a4aaaec83b7b25839c076603fd4",
   "javaLines": 842,
   "copybooks": [
    "CVTRA06Y",
    "CVCUS01Y",
    "CVACT03Y",
    "CVACT02Y",
    "CVACT01Y",
    "CVTRA05Y"
   ]
  },
  {
   "id": "CBTRN02C",
   "file": "CBTRN02C.cbl",
   "lines": 619,
   "statements": 339,
   "blockers": 2,
   "status": "blocked",
   "javaClass": null,
   "cobolSha": "32b7a779b4819e054f47272f0e59a6d14b6c00e03b3444230933c5f3e1c7dc62",
   "javaSha": null,
   "javaLines": 0,
   "copybooks": [
    "CVTRA06Y",
    "CVTRA05Y",
    "CVACT03Y",
    "CVACT01Y",
    "CVTRA01Y"
   ]
  },
  {
   "id": "CBTRN03C",
   "file": "CBTRN03C.cbl",
   "lines": 545,
   "statements": 315,
   "blockers": 10,
   "status": "blocked",
   "javaClass": null,
   "cobolSha": "e994bff4364bd09d66bb345b3137019f94d828038070c69075757a31566447cf",
   "javaSha": null,
   "javaLines": 0,
   "copybooks": [
    "CVTRA05Y",
    "CVACT03Y",
    "CVTRA03Y",
    "CVTRA04Y",
    "CVTRA07Y"
   ]
  }
 ],
 "runs": [
  {
   "program": "CBACT02C",
   "dataset": "carddemo",
   "generatedAt": "2026-12-05T12:52:21.170704Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 52
  },
  {
   "program": "CBACT03C",
   "dataset": "carddemo",
   "generatedAt": "2026-12-05T12:52:24.985807900Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 102
  },
  {
   "program": "CBACT03C",
   "dataset": "edge",
   "generatedAt": "2026-12-05T12:52:28.754901100Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 108
  },
  {
   "program": "CBACT04C",
   "dataset": "carddemo",
   "generatedAt": "2026-12-05T12:52:33.843769600Z",
   "allSame": true,
   "artifacts": 4,
   "sameArtifacts": 4,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt",
    "ACCTFILE.dat",
    "TRANSACT.dat"
   ],
   "records": 252
  },
  {
   "program": "CBACT04C",
   "dataset": "edge",
   "generatedAt": "2026-12-05T12:52:38.707067800Z",
   "allSame": true,
   "artifacts": 4,
   "sameArtifacts": 4,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt",
    "ACCTFILE.dat",
    "TRANSACT.dat"
   ],
   "records": 309
  },
  {
   "program": "CBCUS01C",
   "dataset": "carddemo",
   "generatedAt": "2026-12-05T12:52:42.385008300Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 102
  },
  {
   "program": "CBTRN01C",
   "dataset": "carddemo",
   "generatedAt": "2026-12-05T12:52:48.238094Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 1807
  },
  {
   "program": "CBTRN01C",
   "dataset": "edge",
   "generatedAt": "2026-12-05T12:52:54.578817500Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 1703
  },
  {
   "program": "CBTRN01C",
   "dataset": "missing-custfile",
   "generatedAt": "2026-12-05T12:53:00.037819100Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 4
  },
  {
   "program": "CBTRN01C",
   "dataset": "trn-bytes",
   "generatedAt": "2026-12-05T12:53:05.288707100Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 46
  },
  {
   "program": "CBTRN01C",
   "dataset": "trn-empty",
   "generatedAt": "2026-12-05T12:53:10.523597400Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 4
  },
  {
   "program": "CBTRN01C",
   "dataset": "trn-one",
   "generatedAt": "2026-12-05T12:53:15.853068300Z",
   "allSame": true,
   "artifacts": 2,
   "sameArtifacts": 2,
   "artifactNames": [
    "SYSOUT.txt",
    "rc.txt"
   ],
   "records": 13
  }
 ],
 "runDetail": {
  "CBACT02C/carddemo": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 7626,
     "records": 52,
     "sha": "49fee7f32ca60ee73a9a518f5db3422e94c2553256b09423b3fd60e48cab15dd",
     "javaSha": "49fee7f32ca60ee73a9a518f5db3422e94c2553256b09423b3fd60e48cab15dd",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "vendor/carddemo/app/data/ASCII",
   "missing": null
  },
  "CBACT03C/carddemo": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 5176,
     "records": 102,
     "sha": "2abe3f2da28f77aa229835c7e3c035daffb144d08ae4997ce5f7262ff034ee3e",
     "javaSha": "2abe3f2da28f77aa229835c7e3c035daffb144d08ae4997ce5f7262ff034ee3e",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "vendor/carddemo/app/data/ASCII",
   "missing": null
  },
  "CBACT03C/edge": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 5482,
     "records": 108,
     "sha": "402eaa2de7cc660f144dff5973bc8622e5b554baf96dabcddd51a7b476694daa",
     "javaSha": "402eaa2de7cc660f144dff5973bc8622e5b554baf96dabcddd51a7b476694daa",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "test-data/edge-trn",
   "missing": null
  },
  "CBACT04C/carddemo": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 5626,
     "records": 152,
     "sha": "01a87d35333ba5d74f7aaebde9985e8078ba69a8c0fd361798cbc8a17eb0935e",
     "javaSha": "01a87d35333ba5d74f7aaebde9985e8078ba69a8c0fd361798cbc8a17eb0935e",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    },
    {
     "name": "ACCTFILE.dat",
     "bytes": 15000,
     "records": 50,
     "sha": "00a9fd689c9e572a60101afa688ab210f2f012f70040d219617d6134bb708649",
     "javaSha": "00a9fd689c9e572a60101afa688ab210f2f012f70040d219617d6134bb708649",
     "same": true
    },
    {
     "name": "TRANSACT.dat",
     "bytes": 17500,
     "records": 50,
     "sha": "43e350ac8a91c1ecf108c8ca8ca03da4d602c5019397ed13e17c4208d4fe635d",
     "javaSha": "43e350ac8a91c1ecf108c8ca8ca03da4d602c5019397ed13e17c4208d4fe635d",
     "same": true
    }
   ],
   "inputDir": "vendor/carddemo/app/data/ASCII",
   "missing": null
  },
  "CBACT04C/edge": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 7669,
     "records": 183,
     "sha": "4404f8a6103e5fc0fae3a4996d3ab08523ee4349add3e95c69fff7e07370a4cb",
     "javaSha": "4404f8a6103e5fc0fae3a4996d3ab08523ee4349add3e95c69fff7e07370a4cb",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    },
    {
     "name": "ACCTFILE.dat",
     "bytes": 15000,
     "records": 50,
     "sha": "809999b525f8a623ffc584c73642666bafa614fd09360dbeb51238489ee444ae",
     "javaSha": "809999b525f8a623ffc584c73642666bafa614fd09360dbeb51238489ee444ae",
     "same": true
    },
    {
     "name": "TRANSACT.dat",
     "bytes": 26600,
     "records": 76,
     "sha": "e74410c0a13375d9d405f05e0fefd56899c92a6c2153aeb0f7bc8235664baf9d",
     "javaSha": "e74410c0a13375d9d405f05e0fefd56899c92a6c2153aeb0f7bc8235664baf9d",
     "same": true
    }
   ],
   "inputDir": "test-data/edge",
   "missing": null
  },
  "CBCUS01C/carddemo": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 50176,
     "records": 102,
     "sha": "4113c6194ef8bedfdba73240a97cb9ffaaec619952887c26528139b378386ad9",
     "javaSha": "4113c6194ef8bedfdba73240a97cb9ffaaec619952887c26528139b378386ad9",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "vendor/carddemo/app/data/ASCII",
   "missing": null
  },
  "CBTRN01C/carddemo": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 145710,
     "records": 1807,
     "sha": "ecf20951627795efa62925d664540035877e9aa6493ff6bb3cbba6abfc2ee52e",
     "javaSha": "ecf20951627795efa62925d664540035877e9aa6493ff6bb3cbba6abfc2ee52e",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "vendor/carddemo/app/data/ASCII",
   "missing": null
  },
  "CBTRN01C/edge": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 145938,
     "records": 1703,
     "sha": "c4a2e2c5afc19722f986b46eccb3b2f8001a3f694b9fcf93a54b1db41fe66350",
     "javaSha": "c4a2e2c5afc19722f986b46eccb3b2f8001a3f694b9fcf93a54b1db41fe66350",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "test-data/edge-trn",
   "missing": null
  },
  "CBTRN01C/missing-custfile": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 109,
     "records": 4,
     "sha": "6f2953f97f3c0932337f8501029f79392cb0839be369fa9f1fc9fc8114750e33",
     "javaSha": "6f2953f97f3c0932337f8501029f79392cb0839be369fa9f1fc9fc8114750e33",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 3,
     "records": 1,
     "sha": "e6c21e8d260fe71882debdb339d2402a2ca7648529bc2303f48649bce0380017",
     "javaSha": "e6c21e8d260fe71882debdb339d2402a2ca7648529bc2303f48649bce0380017",
     "same": true
    }
   ],
   "inputDir": "test-data/trn-one",
   "missing": "CUSTFILE"
  },
  "CBTRN01C/trn-bytes": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 3201,
     "records": 46,
     "sha": "f04523ddfdfff4638b94c6e4d324e6461660581ddd5b9238806a4eb8ccb19016",
     "javaSha": "f04523ddfdfff4638b94c6e4d324e6461660581ddd5b9238806a4eb8ccb19016",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "test-data/trn-bytes",
   "missing": null
  },
  "CBTRN01C/trn-empty": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 198,
     "records": 4,
     "sha": "4f8eec50a842bfa9c70876b2140edcd885e3e8972905af4ceede517ddf1b6879",
     "javaSha": "4f8eec50a842bfa9c70876b2140edcd885e3e8972905af4ceede517ddf1b6879",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "test-data/trn-empty",
   "missing": null
  },
  "CBTRN01C/trn-one": {
   "artifacts": [
    {
     "name": "SYSOUT.txt",
     "bytes": 695,
     "records": 13,
     "sha": "4a8037dc492b9ccee99619dfe59a6d6ad34ea8fb907d33d1a0edadda7af9069e",
     "javaSha": "4a8037dc492b9ccee99619dfe59a6d6ad34ea8fb907d33d1a0edadda7af9069e",
     "same": true
    },
    {
     "name": "rc.txt",
     "bytes": 2,
     "records": 1,
     "sha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "javaSha": "9a271f2a916b0b6ee6cecb2426f0b3206ef074578be55d9bc94f6f3fe3ab86aa",
     "same": true
    }
   ],
   "inputDir": "test-data/trn-one",
   "missing": null
  }
 },
 "snippet": {
  "from": 164,
  "lines": [
   "           PERFORM UNTIL END-OF-DAILY-TRANS-FILE = 'Y'",
   "               IF  END-OF-DAILY-TRANS-FILE = 'N'",
   "                   PERFORM 1000-DALYTRAN-GET-NEXT",
   "                   IF  END-OF-DAILY-TRANS-FILE = 'N'",
   "                       DISPLAY DALYTRAN-RECORD",
   "                   END-IF",
   "                   MOVE 0                 TO WS-XREF-READ-STATUS",
   "                   MOVE DALYTRAN-CARD-NUM TO XREF-CARD-NUM",
   "                   PERFORM 2000-LOOKUP-XREF",
   "                   IF WS-XREF-READ-STATUS = 0",
   "                     MOVE 0            TO WS-ACCT-READ-STATUS",
   "                     MOVE XREF-ACCT-ID TO ACCT-ID",
   "                     PERFORM 3000-READ-ACCOUNT",
   "                     IF WS-ACCT-READ-STATUS NOT = 0",
   "                         DISPLAY 'ACCOUNT ' ACCT-ID ' NOT FOUND'",
   "                     END-IF",
   "                   ELSE",
   "                     DISPLAY 'CARD NUMBER ' DALYTRAN-CARD-NUM",
   "                     ' COULD NOT BE VERIFIED. SKIPPING TRANSACTION ID-'",
   "                     DALYTRAN-ID",
   "                   END-IF",
   "               END-IF",
   "           END-PERFORM.",
   "",
   "           PERFORM 9000-DALYTRAN-CLOSE.",
   "           PERFORM 9100-CUSTFILE-CLOSE.",
   "           PERFORM 9200-XREFFILE-CLOSE.",
   "           PERFORM 9300-CARDFILE-CLOSE.",
   "           PERFORM 9400-ACCTFILE-CLOSE.",
   "           PERFORM 9500-TRANFILE-CLOSE.",
   "",
   "           DISPLAY 'END OF EXECUTION OF PROGRAM CBTRN01C'.",
   "",
   "           GOBACK.",
   "",
   "      *****************************************************************",
   "      * READS FILE                                                    *",
   "      *****************************************************************",
   "       1000-DALYTRAN-GET-NEXT.",
   "           READ DALYTRAN-FILE INTO DALYTRAN-RECORD.",
   "           IF  DALYTRAN-STATUS = '00'",
   "               MOVE 0 TO APPL-RESULT",
   "           ELSE"
  ]
 }
};
